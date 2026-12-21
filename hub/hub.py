"""The hub's entry point: `api` and `lan` run the two containers, `phones` and `revoke` are the break-glass."""

import logging
import os
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

import ecovacs
import lan
import public
import watcher
from names import RoomNames
from phones import Phones

API_PORT = 8080
LAN_PORT = 8443
LAN_HEALTH_PORT = 8082
LISTENER_LIMIT = 60

log = logging.getLogger("hub")


def phones():
    return Phones(os.environ.get("STATE_DIR", "."))


def run_api():
    def start(health, bumper):
        link = ecovacs.Link(os.environ["BUMPER_API"])
        names = RoomNames(os.environ.get("STATE_DIR", "."))
        pool = ThreadPoolExecutor(ecovacs.PARALLEL_CALLS * 2)
        robots = public.Robots(link, lambda device: ecovacs.Ecovacs(link, device, names, pool))
        api = public.Api(phones(), robots, names, os.environ["PUBLIC_URL"])
        public.serve(api, API_PORT, beat=lambda: health.beat("public", LISTENER_LIMIT))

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
