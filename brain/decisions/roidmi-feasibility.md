---
type: decision
title: The ROIDMI EVE joins the app through the hub, then is cut off the internet
updated: 2026-12-24
sources:
  - owner 2026-12-21 "Can you add my other vacuum cleaner to bumper?"
  - owner dialog 2026-12-21 "Feasibility check first (Recommended)"
  - owner 2026-12-21 "Can you capture roidmi traffic like you did you ecovac"
  - owner 2026-12-21 "You can run mitmproxy on [the owner's cluster]"
  - owner 2026-12-21 "FWIW, roidmi is running scheduled run now"
  - owner 2026-12-21 "It's a roidmi eve. What is this token you want saved?"
  - owner 2026-12-21 "Can you run out for me and I do remote sign in from my phone?"
  - owner 2026-12-21 "Done", approving the Xiaomi sign-in
  - owner dialog 2026-12-21 "Also cut it off the internet"
  - owner 2026-12-21 "Can you capture map work to learn about it?"
  - owner dialog 2026-12-21 "Also try intercepting uploads"
  - owner 2026-12-21 "phone is connected, xiaomi app open of vacuum, use this opportunity to experiment"
  - owner 2026-12-21 "get an agent to experiment with the app as well, see what we can capture from it"
  - owner 2026-12-21 "nothing to learn from android app?"
  - owner dialog 2026-12-21 "Widened (Recommended)"
  - owner dialog 2026-12-21 "Behind existing basic auth (Recommended)"
  - owner dialog 2026-12-21 "Same rule as the T9 now"
  - owner dialog 2026-12-21 "Tomorrow, from [a morning hour] local time, confirm before you start"
  - owner dialog 2026-12-22 "[a morning hour] today (Recommended)"
  - owner dialog 2026-12-22 "Resume tests (Recommended), Turn on map memory (Recommended), Room/area/spot tries"
  - owner dialog 2026-12-22 "Old map only"
  - owner dialog 2026-12-22 "Yes, I'll be there"
  - owner 2026-12-22 "There is a scheduled clean at [a morning hour] I think"
  - owner dialog 2026-12-22 "Test now, before [the scheduled clean]"
  - owner dialog 2026-12-22 "Try locate, then [another action id] (Recommended)"
  - owner 2026-12-22 "I heard a "thank you""
  - owner 2026-12-22 "It started cleaning, please pause"
  - owner 2026-12-22 "It paused. Leave it paused"
  - owner dialog 2026-12-22 "Leave it paused"
  - owner dialog 2026-12-22 "I heard on [a time during the tries]. Around [an earlier time] I was far and not paying attention, so can't say"
  - owner dialog 2026-12-22 "Now"
  - owner dialog 2026-12-22 "Let the app choose"
  - owner dialog 2026-12-23 "tem como a gente substituir a nuvem da xiaomi por algo rodando no [the owner's cluster]? Preciso de uma conexao local.  Rapido e seguro."
  - owner dialog 2026-12-23 "Tudo local, sem mapa"
  - owner 2026-12-23 "can't we run Mi Home on an rooted android simulator?"
  - owner 2026-12-23 "well, let's see what we can learn from it, we never know"
  - owner 2026-12-23 "you can pilot the emulator, can't you"
  - owner dialog 2026-12-23 "Start, pause, dock, locate (Recommended)", "One room clean (Recommended)", "Deep-clean toggle, restored", "Hub start tries too", "[the owner away from home], use vacuum as needed in this next hour"
  - owner dialog 2026-12-23 "Yes, docked"
  - owner 2026-12-23 "You can keep tokens in file. Never know when the information going to become relevant"
  - https://github.com/marvinformatics/bumper-app/pull/26
  - https://github.com/marvinformatics/bumper-app/pull/29
  - owner dialog 2026-12-23 "Turn it on (Recommended)"
  - owner dialog 2026-12-23 "Both"
  - owner dialog 2026-12-23 "Finish desk checks, then a harmless test (Recommended)"
  - owner dialog 2026-12-23 "Run the safe test (Recommended)"
  - owner dialog 2026-12-23 "Plan it first, show me (Recommended)"
  - owner 2026-12-24 "not sure, manufacturer updated my robot. Every 60s"
  - owner 2026-12-24 "yes, make that configurable as a secret, probably safer to use an dns entry just for this service, if you setup one for me, I can update the robot using the app"
  - owner dialog 2026-12-24 "yes", a local-only DNS name for the tracker
  - owner dialog 2026-12-24 "yes", a read-only device-info check first
  - owner 2026-12-24 "cool, I want to see roidmi on bumper-app too"
  - owner dialog 2026-12-24 "Merge and deploy (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/30
  - owner dialog 2026-12-24 "Turn it back on (Recommended)"
  - owner 2026-12-24 "I would prefer you read the gz and be cloud independent"
  - https://github.com/marvinformatics/bumper-app/pull/31
  - owner dialog 2026-12-24 "Look, read-only (Recommended)"
  - owner dialog 2026-12-24 "Is almost [a late-morning hour], [the scheduled] run is long gone"
  - owner dialog 2026-12-24 "Restore and restart (Recommended)"
  - owner dialog 2026-12-24 "Run only if restored (Recommended)"
  - owner 2026-12-24 "ok"
  - owner dialog 2026-12-27 "Mesmo lugar"
  - owner dialog 2026-12-27 "Vou colocar ele na base manualmente"
  - owner dialog 2026-12-27 "Pode restaurar (Recommended)"
  - owner 2026-12-24 "On error I would like a notification, with map so I can help the robot. Roidmi just errored on me"
---

# The ROIDMI EVE joins the app through the hub, then is cut off the internet

## Orders

2026-12-21: "Can you add my other vacuum cleaner to bumper?" In the dialog the
owner named it: "ROIDMI EVE".

Dialog 2026-12-21, "Should we try the ROIDMI EVE? It would widen the app
beyond the 'Ecovacs via Bumper' scope set on 2026-12-20. You'd get local
control (start, dock, suction, water, consumables, schedules), but no map,
and room cleaning and no-go zones are unproven. One report says this model
may ignore local commands, so step 1 is a cheap feasibility check before
anything is built.": "Feasibility check first (Recommended)". The option
read, trimmed of a key path and a host: "You extract the token yourself and
save it to [a local key file] (mode 600; I'll give you the command, and you
don't paste it here). Then one read-only status check from [a machine on the
owner's network]. If it answers, I come back with the bridge + app +
lockdown plan to approve."

2026-12-21: "Can you run out for me and I do remote sign in from my phone?"
The owner means: the manager runs the token extractor, and the owner approves
the Xiaomi sign-in from the phone. This amends who extracts the token.

Dialog 2026-12-21, "The ROIDMI EVE answers locally with its token. What next?
Note: its map lives only in Xiaomi's cloud, so a local setup gets status and
commands (start, pause, dock, fan, mode, schedules maybe) but no map or room
cleaning.": "Also cut it off the internet". The option read: "Basic control
as above plus block its cloud traffic (REJECT, as researched). Loses Mi Home,
its map and cloud schedules." The "as above" option read, with the cluster
name left out: "A small bridge in [the owner's cluster] talks miio to the
ROIDMI; the app gets a second robot with status, start/pause/dock, fan/mode,
plus the same push watcher (finished/stuck). Keeps the Xiaomi cloud on, so Mi
Home and its map still work."

Dialog 2026-12-21, "ROIDMI map: before cutting it off the internet, grab its
map from Xiaomi's cloud once (you approve the sign-in on your phone again) to
learn the format and keep a static floor-plan image for the app?": "Also try
intercepting uploads". The option read, with the cluster name left out: "Plus
a short test redirecting the map-upload host to a proxy in [the owner's
cluster]; likely fails like the control channel did, Mi Home may miss a map
update during the test." It includes the one-time download.

Dialog 2026-12-21, "ROIDMI in the app: how much should the first version
cover? (After the internet cut there's no live map; the bridge would use
today's downloaded map for rooms and zone coordinates.)": "Widened
(Recommended)". The option read: "Basic set plus room/zone/spot cleaning on
the static map, no-go zones and walls, room rename, schedule editing,
do-not-disturb, consumables, and a cleaning log kept by the bridge. Built in
steps, basic first."

Dialog 2026-12-21, "How should the app reach the ROIDMI bridge?": "Behind
existing basic auth (Recommended)". The option read, with the address left
out: "Same [public address of the Bumper web UI] and password; works from
outside home too."

Dialog 2026-12-21, "When the ROIDMI gets stuck, should the bridge auto-resume
it like the T9 (2 tries, 5 min apart)?": "Same rule as the T9 now". The option
read: "2 tries, 5 min apart, skip low battery, from day one."

Dialog 2026-12-21, "The hub now reads your ROIDMI fine ([its status]).
Before the app can control it through the hub, each command needs one live
try with your OK. May I run that test? It would: start a whole-house clean,
pause after ~20 s, resume, stop, send it to dock; then set fan
quiet→standard (back to how it is) and mode/water unchanged round-trip. About
2 minutes of the robot moving; done via the hub, read back after each step.":
the owner typed "Tomorrow, from [a morning hour] local time, confirm before
you start". The status values and the hour are left out.

## Reason

The robot is not Ecovacs, so Bumper cannot host it; a local miio bridge can.
The read-only check proved that local reads work; local actions are an open
finding ([live test](#live-test-findings)). The owner wants it
controlled from this app and kept off the internet, accepting the loss of Mi
Home and its map.

## What it means

- The [scope](scope-ecovacs-via-bumper.md) widens to a second robot brand:
  the ROIDMI EVE, through a local bridge, next to the Ecovacs robots through
  Bumper.
- The local bridge is the ROIDMI driver inside the [hub](single-gateway.md),
  which talks miio to the robot with its token; there is no separate bridge
  service. The app reaches the ROIDMI only through the hub, and the robot is
  local only.
- The app gets it as a second robot, built in steps, basic first: status,
  start, pause, dock, fan and mode, and the same pushes (finished, stuck);
  then room, zone and spot cleaning on the static map, no-go zones and walls,
  room rename, schedule editing, do-not-disturb, consumables, and a cleaning
  log kept by the hub.
- When the ROIDMI gets stuck, the hub applies the T9's rule from day one: two
  tries, five minutes apart, skipping low battery
  ([push notifications](push-notifications.md)).
- Its cloud traffic is then blocked with REJECT rules, as researched. Mi Home,
  the live map, cleaning history and event pushes stop working; the
  schedules live on the robot and keep running.
- No live map for it: the map lives only in Xiaomi's cloud. A static map
  captured before the cut gives the room ids and coordinates, and the hub
  can keep its own cleaning history by polling.
- Before the block, the map is downloaded once from Xiaomi's cloud, with the
  owner approving the sign-in on the phone again, to learn its format and keep
  a static floor-plan image for the app.
- A short test also redirects the map-upload host to a proxy in the owner's
  cluster, to see whether uploads can be intercepted. It will likely fail like
  the control channel did, and Mi Home may miss a map update during it.
- Manager decision, not an owner order: the hub's ROIDMI driver and the app
  support are built and verified first, and the internet block goes on only
  after local control is proven, so the owner is never left without control.
  The design comes first, as a doc PR.
- Manager decision, not an owner order: the lockdown starts with a 24-hour
  trial that covers a scheduled run and a power cycle.
- Manager decision, not an owner order: the block lets only NTP out, UDP
  port 123.

## Research

No network details of the robot are recorded.

- The owner confirmed the robot is a ROIDMI EVE ("It's a roidmi eve. What is
  this token you want saved?", owner 2026-12-21), and the cloud listing
  confirms the model id `roidmi.vacuum.v60`.
- python-miio supports its local control (`RoidmiVacuumMiot`).
- Its map is cloud-only, and there is no Valetudo or root path.
- Cutting it off from the cloud needs firewall REJECT rules, not DROP.

## Traffic capture

2026-12-21: "Can you capture roidmi traffic like you did you ecovac (there
must be a season with this information)"

2026-12-21: "You can run mitmproxy on [the owner's cluster]"

- A passive capture runs on the owner's router, with no container on it. It
  found the robot's cloud channel is TLS ("OT over TLS"), so the device token
  cannot decrypt it, and map uploads go over HTTPS to Xiaomi storage. It also
  covered a scheduled run the owner flagged ("FWIW, roidmi is running
  scheduled run now", owner 2026-12-21).
- mitmproxy then ran in the owner's cluster behind a router redirect that
  could be switched off, to learn whether the robot checks the server's
  certificate. It does: the channel uses TLS with a device pre-shared key and
  checks the certificate against Xiaomi's private root, and a forged ECDSA
  certificate was rejected with "unknown ca". The control channel cannot be
  intercepted; the map-upload test checks the uploads separately.
- The temporary proxy and redirect are being removed. The robot was offline
  for about a minute and reconnected on its own.
- Local control through the device token is the only path.
- 2026-12-21: "Can you capture map work to learn about it?" The manager
  analysed today's passive capture of the scheduled run, read-only. During a
  clean the robot uploads a map snapshot about every 6 s, each over a fresh
  HTTPS connection to Xiaomi's file storage, at roughly 7–8 KB per
  connection, most of it handshake. It gets the signed upload URLs over its
  pinned control channel.

## Map and app experiment

2026-12-21: "phone is connected, xiaomi app open of vacuum, use this
opportunity to experiment"; then "done" for the sign-in; then "get an agent
to experiment with the app as well, see what we can capture from it".

- The map was downloaded once from Xiaomi's cloud and is stored privately,
  outside the repo: gzip, about 96 KB raw.
- A Xiaomi cloud session is saved privately for the experiment and is deleted
  afterwards.
- The map-upload interception captured nothing: the robot checks the upload
  storage's certificate too, so every upload through the proxy was refused.
  The redirect is off and the proxy removed, which ended the experiment
  (2026-12-22); the proxy's log is kept privately.
- A read-only research agent is running: a 45-minute local property watcher
  while the owner uses the app, a miot spec dump, decoding the map format, the
  cloud reads the app makes, the proxy result, and any LAN traffic between the
  app and the robot.
- 2026-12-21: "nothing to learn from android app?" A second read-only research
  agent fetches the ROIDMI's Mi Home device plugin, the per-model JS bundle,
  through the cloud session, and studies it for miot calls, schedules, the map
  format, rooms and zones. The bundle is stored privately, never in git.
- 2026-12-21: "can I disconect phone?" Yes.

## Plugin study

The Mi Home device plugin was fetched from Xiaomi's cloud and studied without
being run. It is stored privately, outside any repo. Values and ids are not
recorded here. Nothing was written to the robot.

- Every control is a miot property or action usable locally with the token:
  cleaning modes, room, zone and spot cleaning, no-go zones and walls, room
  edits, do-not-disturb, consumables and settings.
- Schedules live on the robot itself.
- The map, cleaning history and event pushes are cloud only.
- The map format is documented.
- For the internet cut: a local bridge keeps all control and the schedules,
  but loses the live map and the history. A static map captured before the
  cut gives room ids and coordinates, and the bridge can keep its own history
  by polling.

## Feasibility result

- 2026-12-21: the owner approved the Xiaomi sign-in: "Done". The manager ran
  the extractor; the token went into a private local key file and was never
  printed, and the full device listing was deleted.
- One read-only local status query over miio worked straight from the LAN.
  It returned battery, state (charging), no faults, fan speed, and the last
  clean's time and area. Nothing else was sent to the robot.

## Live test findings

Found 2026-12-23: over local miio the robot accepts action inputs only as
property-and-value pairs. In that shape the whole-house start works locally.
Locate and pause work too.

- A property write works over local miio: map memory was turned on that way.
- Reads and settings work over Wi-Fi.
- The start action, sent with a bare value as input (the plugin's format,
  and the one Mi Home itself sends to the cloud), got no reply and no effect
  over local miio, twice, on 2026-12-22. Sent as property-and-value pairs on
  2026-12-23, it started a clean locally.
- The driver fix ([#29](https://github.com/marvinformatics/bumper-app/pull/29))
  merged as `644d76e` after review and was deployed 2026-12-23: actions send
  property-and-value pairs, a whole-home clean always sends the whole-home
  task, and deep or normal follows the double-clean setting, the app's
  choice per the owner's "Let the app choose". The hub now shows the ROIDMI's
  map, rooms, area and spot capabilities, and double clean on. Auto-resume
  stays off.
- Dialog 2026-12-23, "...Should the hub let the app start room, area and spot
  cleans on the ROIDMI?": "Turn it on (Recommended)". Map cleaning is on in
  the hub since 2026-12-23: after a restart its log says "map cleaning on".
- Room, area and spot cleans all started over local miio in the pairs shape,
  with the clean details sent as a JSON string (2026-12-23).
- An unknown map id is not refused: the robot cleaned anyway. So the hub
  guards against a stale map itself; that guard merged with #29.
- Locate answered.
- Another action id started a clean over local miio. It was a deep clean
  because "double clean" is switched on in the owner's Mi Home settings, and
  that start follows it.
- Pause worked.
- The robot started a clean the hub did not send, probably the owner's or
  its own schedule; unconfirmed. During it the robot hit a fatal main-brush
  fault and stopped off the dock; the owner is being asked to clear it.
- Auto-resume met its first real case and correctly decided not to resume:
  the robot reported a fault state, not a pause. With auto-resume off it only
  logged that.
- Missed polls bunch up while the robot cleans or is faulted, also after the
  map-upload redirect came off.
- Mi Home may send some commands through Xiaomi's cloud. Any action that is
  cloud only would be lost to the internet block, so the
  [lockdown trial](../plan/master-plan.md) depends on this finding.

Dialog 2026-12-22, asked to try two more small actions while the owner
watches: "Try locate, then [another action id] (Recommended)". During those
tries the owner reported: "I heard a "thank you"". Then: "It started
cleaning, please pause", and "It paused. Leave it paused".

Asked when the "thank you" was heard: "I heard on [a time during the tries].
Around [an earlier time] I was far and not paying attention, so can't say".
The voice line most likely came from locate (manager reading).

Asked what next, with the robot paused off the dock: "Leave it paused".

Asked when to try one start in the cloud's format, which, if it works, means
room, area and spot cleaning can work too: "Now". So today's tries resume:
the start in the cloud's format first, then the form carrying the robot's
real device id. No double-clean writes.

Asked whether double clean should be on for every whole-house clean: "Let
the app choose". So deep or normal becomes an app setting for each
whole-house clean, and the hub never changes the owner's robot setting on its
own. It adds that choice; the driver's start still has to change, as above.

## Local cloud replacement

The ROIDMI gives no position on the local network; only Xiaomi's cloud has
it. Asked whether the hub should read it from the cloud with the owner's
login, the owner answered on 2026-12-23: "tem como a gente substituir a nuvem
da xiaomi por algo rodando no [the owner's cluster]? Preciso de uma conexao
local.  Rapido e seguro."

Closed 2026-12-23 as not feasible without opening the robot. The read-only
research found:

- The robot's cloud channel needs a per-device cloud key, burned into the
  robot together with a certificate, so a local stand-in cannot pass as
  Xiaomi's cloud.
- No root or alternative firmware has been published for this model.

Dialog 2026-12-23, "Pesquisa concluída: não dá para substituir a nuvem da
Xiaomi na ROIDMI EVE sem abrir o robô. Ela só aceita a nuvem com um
certificado e uma chave secreta gravados nela, e ninguém publicou root ou
firmware alternativo para esse modelo. Para ter mapa e posição ao vivo, qual
caminho?": "Tudo local, sem mapa". The other options were a hybrid with the
map from the cloud, researching key extraction, and replacing the robot
later.

So the ROIDMI goes fully local:

- Its pushes were text only, with no map image; since 2026-12-24 the owner
  wants its error pushes with the
  [map picture](robot-location-in-alerts.md). The app view with no map and
  status only was replaced on 2026-12-24 by the
  [local tracker](#local-tracker): the app now shows the ROIDMI's map and
  live position like the T9.
- No cloud-login route.
- The [lockdown trial](../plan/master-plan.md) (hub step 11) stays on the
  plan.
- The start fix for the static map with room, area and spot cleaning is
  deployed (#29), and map cleaning is on since 2026-12-23, on the owner's
  "Turn it on (Recommended)". The robot lost its old map on 2026-12-24 and
  had it restored the same day (see the [local tracker](#local-tracker)).

Owner questions on 2026-12-23, with no decision in them:

- "Can't we figure out key by observing upload from robot and download from
  app?"
- "And does robot exposes any port that we could access?" A scan found no
  open TCP ports, only miio over UDP.
- "Is there a YouTube video showing how to open it?"
- "Warranty is long gone. What else can we try?" Proposed in reply: photos
  of the robot's board first.
- "Robot take over the air firmware. Any chance we can replace what is
  there?" The manager proposed, with no decision yet: inspect the official
  over-the-air package, plus read-only probes of the update status.
- "How is the ota plan?" and "Did robot reached over network after ota
  request?"

Over-the-air findings, 2026-12-23:

- The update-status methods are silent locally, and the robot sent nothing
  to the network after them.
- Xiaomi's official update package is signed, and the robot checks the
  signature before installing, so a modified firmware will not go in.
- The robot runs Linux.

Dialog 2026-12-23, "OTA analysis: Xiaomi's update package is signed
[...], and the robot checks the signature before installing, so a modified
firmware won't go in. The robot runs Linux [...]. Two possible ways in
remain. Which should we pursue?": "Both". The two ways, pursued together:

- a static study of how the robot handles voice packs;
- photos of the robot's board, taken by the owner later, to look for a
  serial port.

2026-12-23: "What if you request update using the app? Does that cause any
extra traffic in the robot?" and "Any 0-day on the signature that could help
us?" The robot rejects firmware-update requests sent locally; it only takes
them from the cloud.

The voice-pack study found that path much weaker than the firmware update,
and the promising way in; the details are kept private. Two links in it are
not confirmed yet. Dialog 2026-12-23, "Voice-pack study result: this is a
much weaker spot than the firmware update. [...] Two links aren't confirmed
yet. What next?": "Finish desk checks, then a harmless test (Recommended)".
So:

- first the two desk checks;
- then, with the owner's OK, a harmless live test.

Dialog 2026-12-23, offering a safe voice-pack test: "Run the safe test
(Recommended)". The robot is pointed at a local listener that cuts the
connection, so the download always fails and nothing is installed or
deleted. A download that succeeded would erase the robot's only factory
voice, and Xiaomi's voice server no longer exists to restore it. This
replaces the earlier idea of installing an unmodified official voice pack.

The safe test succeeded on 2026-12-23: one local command made the robot
fetch from a local address, and nothing on the robot changed.

Dialog 2026-12-23, offering a read-only first step (copy the robot's cloud
identity and settings and back up its voice, leaving the robot as it was):
"Plan it first, show me (Recommended)". The plan is being written privately,
outside the repo, for the owner to review before anything runs.

## Local tracker

2026-12-24: the owner pasted a note on a receiver: a tracker service in the
owner's cluster takes map and position uploads from the robot, on the local
network only. The robot keeps its live copy in memory only. The owner says
the manufacturer gave full access.

- Asked which firmware sends the uploads and how often: "not sure,
  manufacturer updated my robot. Every 60s".
- Asked to keep the address out of the public repo: "yes, make that
  configurable as a secret, probably safer to use an dns entry just for this
  service, if you setup one for me, I can update the robot using the app".
- In the dialog the owner said "yes" to a DNS name for the tracker alone,
  answering on the local network only, with no public DNS record, and "yes"
  to a read-only device-info check first.

So:

- The tracker's address is a secret, set out-of-band, never in the repo.
- The tracker gets its own DNS name, local only; the owner points the robot
  at it from the app.
- A read-only device-info check runs first.

The owner, 2026-12-24: "cool, I want to see roidmi on bumper-app too". With
the tracker's map and position, the ROIDMI shows its map and live position
in the app, like the T9. Its error pushes carry the map picture, on the
owner's later order the same day ([alerts](robot-location-in-alerts.md)).
This replaces the app-view part of the 2026-12-23 choice "Tudo
local, sem mapa"; the robot stays local, with no cloud-login route.

Dialog 2026-12-24, "PR #30 (ROIDMI position and live trail on its map, from
the LAN tracker) is ready: CI is green, it's mergeable, and the coding
agent's own review found issues that are fixed. Merge it and deploy the hub?
No release.": "Merge and deploy (Recommended)". So
[#30](https://github.com/marvinformatics/bumper-app/pull/30) is approved for
merge and a hub deploy, with no release. It merged as `d6a1ebe`. It changed
no app production code, so rc.3 should show the ROIDMI map once the phone is
paired with the hub and the hub serves a map; that is not yet seen on the
phone.

On 2026-12-24 the robot's map memory read off; it was on on 2026-12-22.
Dialog 2026-12-24, "The ROIDMI's map memory ([the robot setting]) now reads
OFF. It was ON on 2026-12-22. Did you switch it off, in the app or by a
reset? If not, turning it back on is a write to the robot, and the hub then
drops the current ROIDMI map until a new one is uploaded.": "Turn it back on
(Recommended)". So map memory is being turned back on, with one write to the
robot, after the owner's answer. The hub hides the ROIDMI map until the
robot uploads a new one.

Asked which map format the hub needs, the owner answered on 2026-12-24: "I
would prefer you read the gz and be cloud independent". So the hub reads the
robot's own map uploads from the tracker, with no cloud copy and no
hand-made file. The map fix is a coding task: read the robot's own map
files. The hidden map shows again once the hub reads an upload that matches
the robot.

The coding agent found that while map memory was off, the robot started a
new map with a different id, no rooms and no zones; the id the hub read
until now came from a stale file. [#31](https://github.com/marvinformatics/bumper-app/pull/31),
the hub drawing the ROIDMI map from the robot's own uploads, merged as
`42e0ebb` and the hub was deployed 2026-12-24, with no release. The hub now
reads the robot's own uploads; the map stays hidden until the robot's next
upload.

On 2026-12-24 the robot lost its rooms and no-go zones that morning, around
its scheduled clean, and is on a new, empty map; private copies of the old
map exist. Asked whether the robot's own map files may be looked at over the
access the owner gave, read-only, changing nothing: "Look, read-only
(Recommended)". Nothing on the robot may be changed without a further OK
from the owner.

Asked whether that day's scheduled clean ran and whether it should run the
next day: "Is almost [a late-morning hour], [the scheduled] run is long
gone". That does not decide whether the next scheduled clean should run; it
stays open, for the owner.

Dialog 2026-12-24, asked whether to restore the old map by saving the map
memory setting permanently, backed up first, then a forced restart, the main
risk being that the robot's local access might not start again: "Restore and
restart (Recommended)". Asked what the robot's second scheduled clean should
do that day: "Run only if restored (Recommended)".

Done and verified 2026-12-24:

- The robot is on its old map again, with rooms and no-go zones identical to
  the backup.
- Map memory is on in both the running and the saved settings.
- The hub has read the restored map. Whether the app shows it is not
  confirmed yet.

Likely cause, an inference: map memory was set only in the robot's running
settings, so a restart lost it, and the next scheduled clean began an empty
map. Lesson: after changing a ROIDMI setting, check that it is also saved.

An abrupt stop has the same effect on the map: the robot returns to the
last map saved in its flash and loses later map updates and counters, since
it saves only on a normal shutdown. After its abrupt stop on 2026-12-25 the
saved map was intact and matched the backup
([alerts](robot-location-in-alerts.md)).

On 2026-12-27, at the start of its clean, the robot failed to find itself
on its map and began a new one with no rooms. The cause is not known; the
dock had not moved. Dialog 2026-12-27, "O ROIDMI não reconheceu a casa
[at the scheduled clean], descartou o mapa e começou outro do zero. A base
dele está no mesmo lugar de antes do dia 25?": "Mesmo lugar".

Dialog 2026-12-27, "Posso restaurar o mapa bom do ROIDMI, com os [rooms], e
reiniciar o robô? Só faço isso com ele de volta na base, no lugar
original.": the owner typed "Vou colocar ele na base manualmente", not a
clear yes. Asked again once the robot was docked, "O ROIDMI está na base
desde as [a late-morning hour], carregando. Posso recuperar agora o mapa
bom, com os [rooms], e reiniciar o robô?": "Pode restaurar (Recommended)".

Restored 2026-12-27: with the robot docked and charging, it was restarted
without its normal shutdown, so it reloaded its last saved map, the good
one; no file on the robot was written, and its state before the restart is
backed up privately. Checked after: the robot has the good map again, the
hub reads it with its rooms, the position script restarted by itself, and
no push was sent. Its next whole-home clean, on 2026-12-28, ran without
the lost-position error, and the hub saw no map change; it stopped on a
main-brush fault. A second clean that day, on the restored map, stopped on
the same fault, so a full clean on it is not yet confirmed. The cause of the earlier failure is still unknown, so it may
happen again.

The robot's uploader used to try once with no retry, so an upload could be
missed right after a restart; the restored map was sent to the tracker by
hand once. On the owner's "ok" (2026-12-24), the robot's uploader now
retries failed uploads, which closes that gap, and a leftover open access on
the robot was closed. Both were backed up first. Not yet tested across a
robot restart.

2026-12-23, in order: "what happen to robot if xiami cloud only answers in
http calls? would that help use capture trafic?"; a screenshot of a post
about eCapture (eBPF TLS capture), with "could this help?"; "can't we run Mi
Home on an rooted android simulator?"; "well, let's see what we can learn
from it, we never know".

- An exploratory experiment: Mi Home runs on a rooted Android emulator on the
  owner's machine, and its cloud traffic is captured privately, outside the
  repo.
- The goal is to learn the cloud-side request formats for start, room
  cleaning and the map.
- The owner signs in to Mi Home personally.
- Every robot action in it needs the owner's OK first.
- It does not change the owner's "Tudo local, sem mapa": the ROIDMI stays
  fully local.

2026-12-23, in order: "signed in", Mi Home on the emulator; "do you need me
next hour?"; "you can pilot the emulator, can't you". In the actions dialog
the owner picked "Start, pause, dock, locate (Recommended)", "One room clean
(Recommended)", "Deep-clean toggle, restored", "Hub start tries too", and
"[the owner away from home], use vacuum as needed in this next hour". Asked
whether the robot was docked: "Yes, docked".

So, for that hour only, the owner gave the OK for these actions, piloted by
the agent:

- start, pause, dock and locate in Mi Home;
- one room clean;
- one double-clean toggle, set back to the owner's setting afterwards;
- the hub's start tries too;
- the robot used as needed while the owner is away.

Outside that hour, every robot action needs the owner's OK again.

Results, 2026-12-23:

- Every Mi Home command goes through Xiaomi's cloud; there is no traffic
  between Mi Home and the robot on the LAN.
- Mi Home's whole-house start sends the same bare-value input the hub used.
- The live map is a cloud file in the same format as the saved map, and its
  map id matched the saved one then, so the saved map was valid on
  2026-12-23. It no longer is: see the [local tracker](#local-tracker).
- The room clean sent from Mi Home stopped by itself after about 40 s, with
  no error.
- The double-clean toggle was turned off and set back; it is on again.
- The emulator is stopped and still signed in. The instrumentation tool was
  removed. The captures are kept private and redacted, outside the repo.
- The key finding came from the hub's tries: locally, the robot takes action
  inputs only as property-and-value pairs
  ([live test findings](#live-test-findings)).
- Then, in the owner's hour, the hub's room, area and spot tries all started
  cleans locally ([live test findings](#live-test-findings)). The robot was
  left docked and charging, settings untouched, well within the hour.

The owner, 2026-12-23: "You can keep tokens in file. Never know when the
information going to become relevant". So future Mi Home captures may keep
raw tokens, in private files outside the repo, never printed. The brain
records only this policy, never a value.

## Replaced

- The options of copying the map in from the cloud or by hand: the owner's
  "I would prefer you read the gz and be cloud independent" (2026-12-24)
  makes the hub read the robot's own map uploads.
- The app-view part of "Tudo local, sem mapa" (2026-12-23), where the ROIDMI
  showed status only with no map or position: the owner's "cool, I want to
  see roidmi on bumper-app too" (2026-12-24), with the local tracker, shows
  its map and live position like the T9.
- "You extract the token yourself", from the feasibility option: the owner
  asked the manager to run the extractor.
- The feasibility-only stage, where the scope was not widened: the owner's
  "Also cut it off the internet" widens it.
- The basic set of the "Also cut it off the internet" option: "Widened
  (Recommended)" adds the controls the plugin study found.
- The separate bridge service and the "Behind existing basic auth
  (Recommended)" access: the owner's hub answers replace both
  ([single gateway](single-gateway.md), [conflicts](../conflicts.md)).

## Applied

Feasibility check done 2026-12-21. The design doc PR,
[#17](https://github.com/marvinformatics/bumper-app/pull/17), merged as
`3700ae5`. Its first review, at `b61f3d2`, asked for changes on ROIDMI
robustness: unknown outcomes, the no-go seed, firmware gating, NTP paths and
job boundaries; they were folded into the rework for the
[hub](single-gateway.md).

The hub's ROIDMI driver, basic set, merged as `aa8cb57`
([#21](https://github.com/marvinformatics/bumper-app/pull/21)) after two
reviews, and is deployed for reads only, with ROIDMI pushes off. It polls
every 15 s; polls are missed in bunches while the robot cleans or is faulted
([live test](#live-test-findings)). The firmware property is empty on this unit, so
the firmware now comes from config for the no-go gate
([#23](https://github.com/marvinformatics/bumper-app/pull/23), `fc5eb82`).

Auto-resume merged as `617a4b4`
([#24](https://github.com/marvinformatics/bumper-app/pull/24)) after two
reviews and is deployed with auto-resume and pushes off: it only logs what it
would do. An app stop always wins over a pending resume, recovery cancels the
check, a comeback fault gets its second try, and low battery is skipped in
both modes, as on the T9. Switching it on needs the owner's live test and
word.

The static map with room, area and spot cleaning merged as `7f3bb13`
([#25](https://github.com/marvinformatics/bumper-app/pull/25)) after two
reviews. The map decoder matches the reference exactly and refuses malformed
files safely. The saved map is now on the hub's state volume (2026-12-23),
and with #29 the hub shows the map, rooms, area and spot capabilities. Map
cleaning is on since 2026-12-23. Map memory read off on 2026-12-24 and is
on again, in both the running and the saved settings
([local tracker](#local-tracker)).

Dialog 2026-12-22, when the first-writes test should run: "[a morning hour]
today (Recommended)". Asked which extras join the same session: "Resume tests
(Recommended), Turn on map memory (Recommended), Room/area/spot tries". So the
session today runs the first writes, the resume actions needed to switch on
auto-resume, turning on the robot's map memory (an owner-approved robot
write; without it the robot may rebuild its map each clean), and the room,
area and spot tries. It starts after a final go from the owner just before.

Asked how to get a map that matches the robot, since yesterday's download was
saved with map memory off: "Old map only". So there is no Xiaomi sign-in
today; the room tries use the old map, and a room id the robot no longer
knows counts as the unknown-map-id test. Asked whether someone will be home
with the floor clear and Mi Home open to watch the whole-house clean: "Yes,
I'll be there".

Manager decisions, not owner orders: map memory is turned on before the first
clean; the pause action is allowed, since the earlier rule covers reading one
status property, not the action. The fix that reads the robot's mop-attached
value as 0 or 1 as well as a bool merged as `0504fd3`
([#26](https://github.com/marvinformatics/bumper-app/pull/26)) on the
manager's own review, and is deployed.

The owner, 2026-12-22: "There is a scheduled clean at [a morning hour] I
think". The robot's own daily clean would leave it out or low on charge at
the planned time, and the test needs it docked and charged. Asked how to fit
the test around it: "Test now, before [the scheduled clean]". So the session
started early on the owner's go, and the robot must be back on its dock
shortly before its scheduled clean.

The first live writes, one try per command read back after each step (a
whole-house clean started, paused after about 20 s, resumed, stopped and sent
to dock, then fan and mode round-trips back to their current values), are
allowed on 2026-12-22 from a morning hour, and only after a fresh
confirmation from the owner right before they start. Then the app support,
verified, then the internet block ([master plan](../plan/master-plan.md)).
