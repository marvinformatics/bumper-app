---
type: decision
title: Every attention push shows on the map where the robot is, then a live trail for the T9
updated: 2026-12-28
sources:
  - owner 2026-12-23 "vc consgue acompanhar onde o robo estah no mapa durante a navegacao?"
  - owner dialog 2026-12-23 "Sim, adicionar, mas o mais importante, eh quando houver qualquer notificacao de robo preso ou qualquer coisa q eu precise interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar facil de encontrar"
  - https://github.com/marvinformatics/bumper-app/pull/27
  - https://github.com/marvinformatics/bumper-app/pull/28
  - https://github.com/marvinformatics/bumper-app/pull/35
  - owner 2026-12-24 "On error I would like a notification, with map so I can help the robot. Roidmi just errored on me"
  - owner dialog 2026-12-24 "Yes, change it (Recommended)"
  - owner dialog 2026-12-24 "Limpar um cômodo (Recommended)"
  - owner 2026-12-24, a screenshot of the ROIDMI's Map tab failing to load
  - owner dialog 2026-12-24 "Sim, após a revisão (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/36
  - https://github.com/marvinformatics/bumper-app/pull/37
  - owner 2026-12-26 "Sim"
  - owner dialog 2026-12-26 "Desligado, sem luz"
  - owner dialog 2026-12-26 "Sim, sem apagar nada (Recommended)"
  - owner dialog 2026-12-27 "Sim, fui eu"
  - https://github.com/marvinformatics/bumper-app/pull/39
  - https://github.com/marvinformatics/bumper-app/pull/40
  - https://github.com/marvinformatics/bumper-app/pull/41
  - https://github.com/marvinformatics/bumper-app/pull/42
  - https://github.com/marvinformatics/bumper-app/pull/43
  - https://github.com/marvinformatics/bumper-app/pull/44
  - https://github.com/marvinformatics/bumper-app/pull/45
  - owner 2026-12-28 "Eu recebi uma notificação de erro e está com o map. Ótimo."
---

# Every attention push shows on the map where the robot is, then a live trail for the T9

## Orders

2026-12-23: "vc consgue acompanhar onde o robo estah no mapa durante a
navegacao?"

Dialog 2026-12-23, "O T9 já aparece andando no mapa do app, com a posição
atualizada a cada ~3 s, mas o trajeto não fica desenhado. Quer que eu
adicione o rastro...?": "Sim, adicionar, mas o mais importante, eh quando
houver qualquer notificacao de robo preso ou qualquer coisa q eu precise
interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar
facil de encontrar".

2026-12-24: "On error I would like a notification, with map so I can help
the robot. Roidmi just errored on me".

## Reason

When the robot is stuck or needs the owner, the owner has to find it. A map
image in the push shows where to go.

## What it means

- First, and the priority: every push that needs the owner (stuck, error,
  anything to step in for) carries a map image showing where the robot is.
- Both robots get it. Since 2026-12-24 the ROIDMI sends a push on error,
  with the map picture showing where it is, so the owner can help it. Its
  map and position come from the
  [local tracker](roidmi-feasibility.md#local-tracker).
- Then the T9's live trail: the path drawn on the app's map during a clean.
  The T9 already moves on the map, its position refreshed about every 3 s.

## Replaced

The live cleaning path sat among the later
[cleaning extras](original-app-gaps.md); the T9 trail now follows the map
image in pushes.

The owner's 2026-12-24 order replaces "The ROIDMI's pushes stay text only
unless the owner says otherwise" and the ROIDMI's pushes being off since its
driver was deployed.

## Applied

The map image in pushes merged as `33bd76c`
([#27](https://github.com/marvinformatics/bumper-app/pull/27)) after two
reviews. The fixes: an attention push is never dropped or delayed, and the
position read is capped at 5 s and can be cancelled. The hub side was
deployed 2026-12-23: healthy, and the new route answers 401 without a token.
The phone side reaches the owner with
[rc.3](rc3-with-roidmi.md).

The T9 live trail merged as `8f208c6`
([#28](https://github.com/marvinformatics/bumper-app/pull/28)) after two
reviews: the app's map draws the T9's path, read from the hub a piece at a
time. The hub side was deployed 2026-12-23: the T9 lists "trace", the
endpoint returned the last job's trace in pages, and it answers 401 without
a token. The phone side ships with [rc.3](rc3-with-roidmi.md)
([master plan](../plan/master-plan.md)).

ROIDMI error pushes, 2026-12-24: the hub saw two ROIDMI errors that day and
sent no push, because ROIDMI pushes were off. They are now on in the running
hub; no real ROIDMI push has been seen on the phone yet. The app draws the
picture only with a robot position. Until #35 below, the hub gave none for
ROIDMI alerts and the robot uploaded its position only when a job ended, so
the ROIDMI's live position and trail during a clean are not confirmed
either. Auto-resume stays off.

The fresh position at error time now has a chosen source, the robot's own
log, which records its position as it drives. Dialog 2026-12-24, "Robot
script": after the ROIDMI stopped with a fault near the dock, the question
asked to change the robot's upload script to also send the last logged
position every few seconds while it moves, keeping a backup, with the
tracker service unchanged. Answer: "Yes, change it (Recommended)".

The hub side merged as `265362d`
([#35](https://github.com/marvinformatics/bumper-app/pull/35)) after an
approving review and green CI, and is live on the hub. It takes the live
position from the robot's upload script and puts it in an error alert only
if it is the newest one and at most 2 minutes old; otherwise the push goes
out without a picture. The robot's upload script now also sends its last
logged position while it moves; it is installed on the robot, with a backup
kept.

Dialog 2026-12-24, "Teste": one test clean of a single room, to see the
live position with the robot moving, after checking the side brush that had
jammed [earlier that day]. Answer: "Limpar um cômodo (Recommended)", for
this one test clean only. During it, live positions reached the tracker
every 4 to 5 s: confirmed.

The same day the owner sent a screenshot of the ROIDMI's Map tab in the
released app: "Could not load the map: Unexpected answer from the server",
because the robot's map origin sits slightly off the grid the app requires.
The app refuses that map, and the same refusal would leave ROIDMI error
alerts without a picture, so "the app needs no change" did not hold in
practice. A hub fix is being built, with no app release needed. Not done
until the owner sees the ROIDMI map in the app. Still not confirmed: a real
ROIDMI error push with the picture on the phone.

The test clean covered one room, with no error; the robot docked by itself
and the hub sent the ROIDMI "finished" push, not yet confirmed as seen on
the phone. Live positions came in bursts, mostly 4 to 6 s apart, with two
gaps longer than the 2-minute alert limit; an error in such a gap would push
without a picture. The trail updates only when the job ends. A follow-up
for those gaps has started.

The map fix is [#36](https://github.com/marvinformatics/bumper-app/pull/36).
Its hub and app tests pass locally and the app accepted the robot's real
maps, but CI cannot run the app tests while the site it downloads Java from
is down. Dialog 2026-12-24, "Mapa", asking to put the fix on the hub before
the merge if the independent review approves: "Sim, após a revisão
(Recommended)". A one-time OK to run the hub from #36's reviewed commit
before the merge, for #36 only; #36 still merges only on green CI. The
review approved with no findings. #36 ran on the hub from 2026-12-24 and
merged as `4f62dff` once CI, now on [Corretto](java-from-corretto.md), was
green; the hub runs its code.

[#37](https://github.com/marvinformatics/bumper-app/pull/37) keeps the live
position in the alert through a repeated path upload, makes the heading
optional, and limits the position's age to 120 s. Merged as `ffeb30e` by
the normal rule after an approving review; the hub runs it since
2026-12-26.

The robot's upload script is getting denser position sources: in a replay
of a real clean the longest gap between positions was 43 s. Approved at
review and installed on 2026-12-26, still running, with the old script kept
for rollback; nothing is posted while the robot is docked. Its first real
clean, a short one, sent 66 live positions over about 11 minutes: median gap
5 s, 90th percentile 18 s, longest 80 s. Half carried no heading, so the
heading-less form from #37 is needed in practice.

On 2026-12-25 the ROIDMI left the network in the middle of its scheduled
clean and had not come back by the next morning. The owner was told and
sent a map with the last position. The hub sent no alert then: it alerted
only on an error the robot reports, not when the robot went silent.

On 2026-12-26 the owner found it ("Sim", to "Conseguiu encontrar o robô?").
Dialog 2026-12-26, "Você achou o ROIDMI, mas às [a late-morning hour] ele
ainda estava fora da rede. Como ele estava?": "Desligado, sem luz".

The ROIDMI came back on 2026-12-26, booted, docked and charging, with no
fault in its log since boot (the manager's read-only findings). What the
evidence says about the power loss:

- On a normal low-battery shutdown this robot saves its working map and
  logs to its flash; its last saved log, from June, shows exactly that. On
  2026-12-25 nothing was saved, so that shutdown did not run: the robot
  stopped abruptly. The cause is not known; a battery or contact fault, or
  a crash, are only guesses.
- It had been back from its earlier clean that day for some hours before
  the lost job; its battery level at the loss is not known.
- The lost job's logs were in memory only and are gone. The position
  script installed on 2026-12-24 is neither shown to be the cause nor ruled
  out; it ran through a full clean on 2026-12-25 without trouble.
- After an abrupt stop the robot returns to the last map saved in its flash
  and loses later map updates and counters.
- On 2026-12-27 the robot did not switch off, but the clean was short: the
  owner paused it after about 12 minutes ("Sim, fui eu", to whether the
  pause from an app was the owner's), so the abrupt stop of 2026-12-25 was
  neither reproduced nor explained. Its battery drained fast during the
  clean; the quick rise after the boot of 2026-12-26 may have been the gauge
  settling, since a later charge looked slower. A worn battery stays a
  suspicion, not a finding.

The hub behaved as designed in its first real case: map memory on, the
robot seen answering again, the job ended out of sight so no "finished"
push, and one "back" push sent, the first real one. Whether the owner's
phone showed it is not confirmed.

A hub bug found 2026-12-27: after the owner's pause the robot fell asleep
off its dock, and the hub pushed "finished". Fixed by
[#43](https://github.com/marvinformatics/bumper-app/pull/43), merged
2026-12-27 as `38ee1f0` after an independent approving review and green CI,
deployed to the hub the same day and watched for 5 minutes with no unwanted
push; no app release needed. The rule now:

- A job paused and then asleep off its dock stays open and sends no
  "finished". It goes on if resumed, and ends when the robot docks, which
  still sends "finished", or when a new clean starts.
- A robot that falls asleep with an error open closes the job with only its
  error.
- A failed "back" push is retried like an "out of reach" one.

Manager decision, not an owner order: no "paused and asleep" push for now,
since it would need a new push type and an app release. The owner was told
and has not answered. Seen on the real robot 2026-12-27: put back on its
dock, it went from asleep to idle for about 11 seconds, then to charging,
and #43 holds the job open through that. Not confirmed on the real robot:
its readings when it starts a new clean after a sleep.
[#44](https://github.com/marvinformatics/bumper-app/pull/44), the small
follow-up with the review's non-blocking findings, was approved and merged
as `c0e1d9e`, deployed to the hub 2026-12-27, with the running code checked
against the commit. [#45](https://github.com/marvinformatics/bumper-app/pull/45),
more follow-ups for a held sleep, was approved and merged as `b3fecc4`,
deployed to the hub 2026-12-28 and checked against the commit. The rule
now: after a held sleep, a higher clean time counts as a resume only while
the robot is cleaning, going home or docked, never asleep or idle. A rule
that kept the higher figures on readings with the task off was tried and
dropped: it could silence the "finished" of an ordinary clean after a
missed poll, only to guard against a zero reading on the dock that nobody
has seen. Accepted as is: a robot resumed unseen, then going home, then
docked with zero readings reports zeros.

Built from the owner's order for an error notification with a map, all
merged by the normal rule:

- [#39](https://github.com/marvinformatics/bumper-app/pull/39) (`671d1b2`),
  on the hub: one "out of reach" push when, during a job, neither a poll
  answer nor a tracker post has come for 10 minutes, with the job's last
  position and its time; a "back" push when the robot answers again; no
  "finished" push for a job that ended while out of reach. The 10 minutes
  rest on two jobs.
- [#40](https://github.com/marvinformatics/bumper-app/pull/40) (`a5784c0`),
  on the hub: an error still open when the robot returns is sent again,
  once per return. In the app, "stopped answering" has its own
  notification and never clears an error, alert pictures show the time of
  the position, and unknown push types show "Robot needs attention".
- [#42](https://github.com/marvinformatics/bumper-app/pull/42) (`940b10c`),
  app only: a late "out of reach" after "finished" is dropped.

The hub sent the "out of reach" push once for the real silent job. rc.4
ignores that push type; [rc.5](rc5-silent-robot.md), published 2026-12-26
on the owner's word, shows it.
[#41](https://github.com/marvinformatics/bumper-app/pull/41), names for the
ROIDMI's fault codes from the display texts in the public spec, merged as
`3931b64` and ships in rc.5.

Dialog 2026-12-26, after an agent's permission request was refused,
whether it may run the tests for the silent-robot push on the owner's
machine: "Sim, sem apagar nada (Recommended)". The working rule for this
task: test runs write to new folders and use no delete command.

A real ROIDMI error push with its picture reached the owner's phone,
confirmed by the owner (2026-12-27 or 2026-12-28): "Eu recebi uma
notificação de erro e está com o map. Ótimo." Tapping it opened the app on
its home tab with nothing about the alert; the owner wants the tap to open
the robot, its error and the map with its location
([decision](alert-tap-opens-robot.md)).
