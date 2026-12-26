"""The hub's entry point: `api` and `lan` run the two containers, `phones` and `revoke` are the break-glass."""

import logging
import os
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

import alerts
import ecovacs
import errors
import lan
import miot
import public
import roidmi
import roidmi_map
import roidmi_tracker
import watcher
from names import RoomNames
from phones import Phones

API_PORT = 8080
LAN_PORT = 8443
LAN_HEALTH_PORT = 8082
LISTENER_LIMIT = 60
ROIDMI_LIMIT = 120

log = logging.getLogger("hub")


def phones():
    return Phones(os.environ.get("STATE_DIR", "."))


def roidmi_token():
    try:
        with open(os.environ.get("ROIDMI_TOKEN_FILE", "/roidmi/token")) as f:
            token = f.read().strip()
    except FileNotFoundError:
        return None
    if len(token) != 32 or not all(c in "0123456789abcdefABCDEF" for c in token):
        log.error("the ROIDMI token isn't 32 hex digits, so the ROIDMI is left out")
        return None
    return token


def _on(value):
    return "on" if value else "off"


def start_tracker():
    url = os.environ.get("ROIDMI_TRACKER_URL", "").strip()
    if not url:
        return None
    if not roidmi_tracker.usable_url(url):
        log.error("ROIDMI_TRACKER_URL isn't an http or https URL, so the tracker is left out")
        return None
    tracker = roidmi_tracker.Tracker(url)
    threading.Thread(target=tracker.run, args=(threading.Event(),), daemon=True).start()
    return tracker


def alert_where(robots):
    def where(robot_id):
        robot = robots().get(robot_id)
        return getattr(robot, "alert_positions", robot.positions)()

    return where


def start_roidmi(health, send, state, names=None):
    host = os.environ.get("ROIDMI_HOST")
    token = roidmi_token() if host else None
    if not token:
        log.info("no ROIDMI configured")
        return []
    robot_id = os.environ.get("ROIDMI_ID", "roidmi")
    pushes = os.environ.get("ROIDMI_PUSHES", "false") == "true"
    resumes = os.environ.get("ROIDMI_RESUME", "false") == "true"
    map_cleaning = os.environ.get("ROIDMI_MAP_CLEANING", "false") == "true"
    tracker = start_tracker()
    gate = miot.Gate()
    client = miot.Miio(host, token, miot.MessageIds(os.path.join(state, "roidmi-ids.json")))
    watch = roidmi.Watch(robot_id, os.path.join(state, "roidmi.json"), send, pushes, resumes=resumes, alive=tracker.last_post if tracker else None)
    driver = roidmi.Roidmi(
        robot_id,
        os.environ.get("ROIDMI_NAME", "ROIDMI EVE"),
        client,
        gate,
        watch,
        configured_firmware=os.environ.get("ROIDMI_FIRMWARE", "").strip(),
        static_map=roidmi_map.StaticMap(os.environ.get("ROIDMI_MAP_FILE") or os.path.join(state, "roidmi-map.gz")),
        names=names,
        map_cleaning=map_cleaning,
        tracker=tracker,
    )
    log.info("ROIDMI %s, pushes %s, auto-resume %s, map cleaning %s, tracker %s", robot_id, _on(pushes), _on(resumes), _on(map_cleaning), _on(tracker))

    def run():
        try:
            driver.read_firmware()
        except errors.ApiError as e:
            log.warning("firmware not read: %s", e.detail)
        roidmi.poll_forever(watch, driver, gate, lambda: health.beat("roidmi", ROIDMI_LIMIT), threading.Event())

    threading.Thread(target=run, daemon=True).start()
    return [driver]


def run_api():
    def start(health, bumper, send):
        state = os.environ.get("STATE_DIR", ".")
        link = ecovacs.Link(os.environ["BUMPER_API"])
        names = RoomNames(state)
        pool = ThreadPoolExecutor(ecovacs.PARALLEL_CALLS * 2)
        found = alerts.Alerts(state, alert_where(lambda: robots))
        others = start_roidmi(health, found.sending(send), state, names)
        robots = public.Robots(link, lambda device: ecovacs.Ecovacs(link, device, names, pool), others)
        api = public.Api(phones(), robots, names, os.environ["PUBLIC_URL"], found)
        public.serve(api, API_PORT, beat=lambda: health.beat("public", LISTENER_LIMIT))
        return found.sending(send)

    watcher.main(start)


def run_lan():
    logging.basicConfig(level=os.environ.get("LOG_LEVEL", "INFO"), format="%(asctime)s %(levelname)s %(message)s")
    sources = lan.Sources(lan.networks(os.environ.get("LAN_CLIENTS", "")), lan.networks(os.environ.get("LAN_DENY", "")))
    if not os.environ.get("LAN_CLIENTS"):
        log.error("LAN_CLIENTS is empty, so every client is refused")
    login = lan.Login(os.environ["PAIR_USER"], os.environ["PAIR_HASH"])
    handler = lan.Lan(phones(), login, lan.Limiter(), os.environ["PUBLIC_URL"])
    certificate = lan.Certificate(os.environ.get("TLS_DIR", "/tls"))
    certificate.context()
    health = watcher.Health(follows_broker=False)
    watcher.serve_health(health, LAN_HEALTH_PORT)
    lan.serve(handler, sources, certificate, LAN_PORT, beat=lambda: health.beat("lan", LISTENER_LIMIT))
    log.info("LAN listener on %d", LAN_PORT)
    threading.Event().wait()


def main(args, out=sys.stdout):
    command = args[0] if args else ""
    if command == "api":
        run_api()
    elif command == "lan":
        run_lan()
    elif command == "phones":
        for phone in phones().listed():
            used = phone["last_used"]
            when = time.strftime("%Y-%m-%d %H:%M", time.localtime(used)) if used else "never"
            print(f"{phone['id']}  {phone['name']}  last used {when}", file=out)
    elif command == "revoke" and len(args) == 2:
        revoked = phones().revoke(args[1])
        print("revoked" if revoked else "no such phone", file=out)
        return 0 if revoked else 1
    else:
        print("usage: hub.py api | lan | phones | revoke <phone id | all>", file=out)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
