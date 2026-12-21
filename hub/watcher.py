"""Listens to the robot's reports on Bumper's MQTT broker and pushes what the owner should know.

Configuration comes from the environment, set by the deployment:
  MQTT_HOST, MQTT_PORT (8883)  Bumper's broker
  MQTT_CA_FILE                  Bumper's CA certificate; the broker's name is not checked, the CA is
  BUMPER_API                    Bumper's REST API, which relays commands and reads to the robot
  FCM_KEY_FILE                  the service account key that sends the pushes
  STATE_DIR                     where the job being followed and the jobs already notified are kept
"""

import http.server
import json
import logging
import os
import queue
import signal
import threading
import time
import urllib.request

import fcm
from detector import Check, Detector, Push, Resume, Store

CLIENT_ID = "bumper-watcher@bumper/watcher"
REPORTS = "iot/atr/+/+/+/+/j"
STALE_SECONDS = 60
TICK_SECONDS = 5
TICK_LIMIT = 60
WORKER_LIMIT = 180
DRAIN_SECONDS = 20
HEALTH_PORT = 8081
MQTT_LIMIT = 60
MQTT_SUCCESS = 0
LOOP_SECONDS = 1.0
RECONNECT_LIMIT = 30

log = logging.getLogger("watcher")


class Reports:
    """Parses one MQTT report into its event name, the robot (did, class, resource) and body data."""

    @staticmethod
    def parse(topic, payload):
        parts = topic.split("/")
        if len(parts) != 7 or parts[:2] != ["iot", "atr"]:
            return None
        try:
            document = json.loads(payload)
        except ValueError:
            return None
        body = document.get("body", {}) if isinstance(document, dict) else {}
        data = body.get("data") if isinstance(body, dict) else None
        return parts[2], (parts[3], parts[4], parts[5]), data if isinstance(data, dict) else {}


class Health:
    """Alive while every thread that beats has beaten within its limit. The broker's state is
    reported, never a reason to restart: a Bumper restart must not take the hub down with it."""

    def __init__(self, clock=time.monotonic, follows_broker=True):
        self._clock = clock
        self._down_since = clock()
        self._connected = False
        self._follows_broker = follows_broker
        self._beats = {}

    def connected(self):
        self._connected = True

    def disconnected(self):
        if self._connected:
            self._down_since = self._clock()
        self._connected = False

    def beat(self, name, limit):
        self._beats[name] = (self._clock(), limit)

    def ok(self):
        now = self._clock()
        return all(now - at < limit for at, limit in self._beats.values())

    def status(self):
        status = {"alive": self.ok()}
        if self._follows_broker:
            if self._connected:
                status["broker"] = "connected"
            else:
                status["broker"] = "down" if self._clock() - self._down_since >= STALE_SECONDS else "connecting"
        return status


class Refused(RuntimeError):
    pass


class Bumper:
    """Reads Bumper's device list and sends commands to a robot through its REST API, as the app does."""

    def __init__(self, base, post=None):
        self._base = base.rstrip("/")
        self._post = post or self._http_post

    def devices(self):
        devices = self._post(f"{self._base}/api/appsvr/app.do", {"todo": "GetGlobalDeviceList"}).get("devices")
        if not isinstance(devices, list):
            raise RuntimeError(f"device list without devices: {devices!r}")
        return devices

    def robot_count(self):
        return len(self.devices())

    def check(self):
        try:
            log.info("Bumper's REST API at %s answers, %d robots", self._base, self.robot_count())
        except Exception as e:
            log.warning("Bumper's REST API at %s doesn't answer: %s", self._base, e)

    def resume(self, robot):
        self._command(robot, "clean_V2", {"act": "resume"})

    def go_charge(self, robot):
        self._command(robot, "charge", {"act": "go"})

    def clean_info(self, robot):
        return self._command(robot, "getCleanInfo_V2", {})

    def battery(self, robot):
        value = self._command(robot, "getBattery", {}).get("value")
        if not isinstance(value, int):
            raise RuntimeError(f"battery reading without a level: {value!r}")
        return value

    def charging(self, robot):
        try:
            value = self._command(robot, "getChargeState", {}).get("isCharging")
        except Refused as e:
            log.warning("%s, taken as not charging", e)
            return False
        if isinstance(value, str) and value.strip().isdigit():
            value = int(value)
        if not isinstance(value, int):
            log.warning("charge state without an integer isCharging (%r), taken as not charging", value)
            return False
        return value == 1

    def _command(self, robot, name, data):
        did, kind, resource = robot
        request = {
            "cmdName": name,
            "payload": {
                "header": {
                    "ts": str(int(time.time() * 1000)),
                    "tzm": time.localtime().tm_gmtoff // 60,
                    "pri": "1",
                    "ver": "0.0.50",
                },
                "body": {"data": data},
            },
            "toId": did,
            "toType": kind,
            "toRes": resource,
            "payloadType": "j",
            "td": "q",
        }
        answer = self._post(f"{self._base}/api/iot/devmanager.do", request)
        body = answer.get("resp", {}).get("body", {})
        if answer.get("ret") != "ok":
            raise RuntimeError(f"Bumper failed {name}: {answer.get('ret')} {answer.get('debug')}")
        if body.get("code", 0) != 0:
            raise Refused(f"robot refused {name}: {answer.get('ret')} {body.get('code')} {body.get('msg')}")
        result = body.get("data")
        return result if isinstance(result, dict) else {}

    @staticmethod
    def _http_post(url, body):
        request = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json"})
        with urllib.request.urlopen(request, timeout=40) as response:
            return json.load(response)


class Runner:
    """Runs the detector's actions one by one, outside the lock that guards the detector."""

    def __init__(self, detector, lock, send, bumper, beat=lambda: None):
        self._detector = detector
        self._lock = lock
        self._send = send
        self._bumper = bumper
        self._beat = beat
        self._queue = queue.Queue()
        self._failing = set()

    def report(self, event, robot, data):
        with self._lock:
            self.submit(self._detector.report(event, robot, data))

    def tick(self):
        with self._lock:
            self.submit(self._detector.tick())

    def submit(self, actions):
        for action in actions:
            self._queue.put(action)

    def drain(self):
        """Runs every queued action on the calling thread; the tests use it instead of a worker."""
        while not self._queue.empty():
            self._take(self._queue.get())

    def work_forever(self):
        while True:
            self._beat()
            try:
                action = self._queue.get(timeout=TICK_SECONDS)
            except queue.Empty:
                continue
            self._take(action)

    def wait_idle(self, timeout):
        """Waits until every queued action ran, for at most `timeout` seconds; True if they did."""
        end = time.monotonic() + timeout
        with self._queue.all_tasks_done:
            while self._queue.unfinished_tasks:
                left = end - time.monotonic()
                if left <= 0:
                    return False
                self._queue.all_tasks_done.wait(left)
        return True

    def _take(self, action):
        try:
            self._run(action)
        except Exception:
            log.exception("action %s failed", type(action).__name__)
        finally:
            self._queue.task_done()

    def _run(self, action):
        if isinstance(action, Push):
            self._push(action.message)
        elif isinstance(action, Check):
            info = battery = charging = None
            try:
                info = self._read(self._bumper.clean_info, action.robot)
                if info is not None:
                    battery = self._read(self._bumper.battery, action.robot)
                if battery is not None:
                    charging = self._read(self._bumper.charging, action.robot)
            finally:
                with self._lock:
                    self.submit(self._detector.checked(action.key, info, battery, charging))
        elif isinstance(action, Resume):
            ok = False
            try:
                ok = self._resume(action)
            finally:
                with self._lock:
                    self.submit(self._detector.resume_done(action.key, ok))

    def _push(self, message):
        kind = message["message"]["data"]["type"]
        try:
            self._send(message)
            log.info("push %s sent", kind)
        except Exception:
            log.exception("push %s failed", kind)

    def _resume(self, action):
        send = self._bumper.go_charge if action.dock else self._bumper.resume
        return self._read(send, action.robot) is not None

    def _read(self, read, robot):
        """Calls `read`: None when it fails, True when it worked without an answer."""
        name = read.__name__
        try:
            result = read(robot)
        except Exception as e:
            if name in self._failing:
                log.warning("%s failed again: %s", name, e)
            else:
                self._failing.add(name)
                log.exception("%s failed", name)
            return None
        self._failing.discard(name)
        return True if result is None else result


def serve_health(health, port=HEALTH_PORT):
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path != "/healthz":
                self.send_response(404)
                self.end_headers()
                return
            status = health.status()
            body = json.dumps(status).encode()
            self.send_response(200 if status["alive"] else 503)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *args):
            pass

    server = http.server.ThreadingHTTPServer(("", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server


def check_in_background(bumper):
    thread = threading.Thread(target=bumper.check, daemon=True)
    thread.start()
    return thread


def tick_forever(runner, beat):
    while True:
        beat()
        time.sleep(TICK_SECONDS)
        try:
            runner.tick()
        except Exception:
            log.exception("tick failed")


def listen(client, host, port, beat, stopping):
    """Runs the MQTT client until `stopping` is set, retrying every failed or lost connection, and beats
    between network rounds and before each try."""
    client.connect_async(host, port)
    delay = 1
    while not stopping.is_set():
        beat()
        try:
            client.reconnect()
        except OSError as e:
            log.warning("broker unreachable: %s", e)
        else:
            while client.loop(LOOP_SECONDS) == MQTT_SUCCESS:
                beat()
                if client.is_connected():
                    delay = 1
        if stopping.wait(delay):
            break
        delay = min(delay * 2, RECONNECT_LIMIT)


def main(start=lambda health, bumper, send: None):
    import paho.mqtt.client as mqtt

    logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"), format="%(asctime)s %(levelname)s %(message)s")
    with open(os.environ["FCM_KEY_FILE"]) as f:
        sender = fcm.Fcm(json.load(f))
    store = Store(os.path.join(os.environ.get("STATE_DIR", "."), "state.json"))
    health = Health()
    host, port = os.environ["MQTT_HOST"], int(os.environ.get("MQTT_PORT", "8883"))
    log.info("broker %s:%d, Bumper's REST API %s", host, port, os.environ["BUMPER_API"])
    bumper = Bumper(os.environ["BUMPER_API"])
    runner = Runner(
        Detector(store, time.time),
        threading.Lock(),
        sender.send,
        bumper,
        beat=lambda: health.beat("worker", WORKER_LIMIT),
    )
    serve_health(health)
    start(health, bumper, sender.send)
    threading.Thread(target=runner.work_forever, daemon=True).start()
    threading.Thread(target=tick_forever, args=(runner, lambda: health.beat("tick", TICK_LIMIT)), daemon=True).start()
    check_in_background(bumper)

    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=CLIENT_ID)
    client.tls_set(ca_certs=os.environ["MQTT_CA_FILE"])
    client.tls_insecure_set(True)

    def on_connect(client, userdata, flags, reason, properties):
        if reason.is_failure:
            log.warning("broker refused the connection: %s", reason)
            return
        health.connected()
        client.subscribe(REPORTS)
        log.info("connected, listening to %s", REPORTS)

    def on_disconnect(client, userdata, flags, reason, properties):
        health.disconnected()
        log.warning("disconnected: %s", reason)

    def on_message(client, userdata, message):
        report = Reports.parse(message.topic, message.payload)
        if report is None:
            return
        try:
            runner.report(*report)
        except Exception:
            log.exception("report %s failed", report[0])

    client.on_connect = on_connect
    client.on_disconnect = on_disconnect
    client.on_message = on_message

    stopping = threading.Event()

    def stop(signum, frame):
        log.info("stopping; queued pushes go out first")
        stopping.set()
        client.disconnect()

    signal.signal(signal.SIGTERM, stop)
    listen(client, host, port, lambda: health.beat("mqtt", MQTT_LIMIT), stopping)
    if not runner.wait_idle(DRAIN_SECONDS):
        log.warning("stopped with actions still queued")


if __name__ == "__main__":
    main()
