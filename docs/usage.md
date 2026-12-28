---
title: Using the app
nav_order: 2
---

# Using the app

Back steps out one level at a time: it cancels a connection edit, clears the drawn rectangle, returns the map to **Rooms** (keeping the rooms you picked there), clears that room selection, then goes to **Home**; on **Home** it closes the app.

## Pair with the hub

The app talks to the [hub](hub.md), which pairs a phone once, at home.

1. Enter the hub's LAN address, `https://<lan-name>:30843`, and the username and password. The name of this phone is filled in from the model; change it if you like.
2. Tap **Pair** and pick a robot from the list the hub returns.

The password is used only to pair and is never kept. The hub answers with a token, which the app keeps encrypted with AES-256-GCM under a key in the Android Keystore; only the ciphertext is stored, in preferences that backups and device transfers leave out. The hub also gives its public URL, which works at home and away; the app follows it when the hub moves it.

The app follows a new public URL only when it is `https` and under the same parent domain as the LAN address; any other answer leaves the URL as it is.

The app goes back to pairing when the hub no longer knows the token (the phone was revoked), whatever call finds it out, a write included, or when the Keystore key is gone (after a restore, for example). Any other Keystore failure keeps the pairing and says so; reopening the app tries again. The Bumper login an earlier version kept stays until you pair, so updating away from home never cuts the app off. The room names kept on the phone for each robot's current map go to the hub right after pairing; the phone forgets them only once the hub has them, and tries again at each start until then.

While the app opens with a stored pairing, it shows the saved robot's name and "Connecting to the hub…", with **Change connection** already there. When the hub doesn't answer (no network, the hub off, or a hub that answers only at home), the pairing stays. The app says it can't reach the hub, why, and that the hub may answer only on the home network. **Retry** tries again. While the app stays open, it also tries again by itself, first after 10 s and then less and less often, up to every 5 minutes. These timed tries wait while the app is in the background or the connection form is open. When the phone moves to another network, the app tries at once, also in the background, but not while the connection form is open. **Change connection** opens the pairing form; the stored pairing stays until a new one succeeds, and **Cancel** or Back returns to the robot's name. Once a new pairing succeeds, whether from here or from the pencil above a robot, the old hub's robot is gone: **Cancel** or Back shows the new hub's robots to pick from. A card opened from a notification still shows on top, with its kept picture; once the hub answers, the ring shows where the robot was. A Bumper login whose server doesn't answer behaves the same. The pairing form shows only when nothing is paired, when the hub no longer knows the token, or when you choose to change the connection.

Until the hub takes over, **Connect straight to Bumper instead** still offers the Bumper server URL, user and password. Picking a Bumper robot drops the pairing, and pairing drops the Bumper login.

The pencil at the top switches hub, server or robot. With two or more robots, the robot's name at the top opens a menu of them, each marked online or offline, with a check by the one shown; one tap switches, and nothing is sent to either robot. Whichever way a robot is picked, from this menu or with the pencil, the app stays on the same tab when the new robot has it, otherwise it goes to **Home**, and it opens on that robot at the next start. Switching drops what was shown for the robot left: its map, path, position, room selection, and any unsaved no-go edits, as leaving the **No-go** mode does. The menu is off while no-go zones or a schedule are being saved.

## Home

- The card shows what the robot is doing (cleaning, paused, returning to dock, charging, docked, idle), its battery, the area and time of the current job, and any error codes.
- **Clean all**, **Pause** or **Resume**, **Stop**, **Return to dock** and **Locate** (the robot plays a sound).
- Quick settings: suction (quiet, standard, max, max+), water flow (1 to 4, only while the mop is attached) and passes (1 or 2). On the ROIDMI, suction and water flow also have **Off**, and the cleaning mode is sweep, mop, or sweep and mop. Its Settings tab has **Double clean**: with it on, **Clean all** goes over the whole home twice.

The status refreshes every few seconds while the app is open.

The screens follow what each robot can do, as the hub lists it: without `map` there is no **Map** tab, the **Rooms**, **Zone** and **No-go** modes need `rooms`, `area` and `zones`, and schedules need `schedules`. The ROIDMI lists `map`, `rooms`, `area` and `spot` once the hub has its map, and `trace` with the hub's tracker set. Its map then shows where it is and the path of its clean, like the T9's, but moving in steps of about a minute, as the robot reports it.

## Map

Pinch to zoom; drag with one finger to pan in **Rooms** mode, and in **No-go** mode away from a zone; double-tap to fit the whole map again. **Reload map** fetches it again. When the map cannot be loaded, the screen shows why, with a **Retry** button; when a reload fails, the map on screen stays and a message at the bottom says why.

- **Rooms:** tap rooms to select them, then **Clean selected**. The first tap of a double-tap also counts as a tap, so double-tapping a room toggles it. With one room selected, **Rename** gives it a name; through the hub, names are kept in the hub, per map, and every phone sees them. Straight through Bumper they stay on the phone.
- **Zone:** drag a rectangle, then **Clean zone**.
- **No-go:** edit the no-go zones, then **Save** to write them to the robot, or **Cancel** (or Back) to drop the edits. Switching to another mode drops them too; switching tabs or rotating the phone keeps them.
  - Drag a zone to move it. Tap a zone to choose it, then drag one of its corner handles to resize it.
  - **Add zone** puts a 1 m square in the middle of the view; **Delete zone** removes the chosen zone after you confirm.
  - Zones move and resize in 5 cm steps (one map cell), stay on the map, and are never smaller than 30 cm a side.
  - A zone that isn't an upright rectangle is drawn dashed: it can be deleted but not moved or resized.
  - With a screen reader, the map announces how many zones there are and which one is chosen, and offers actions to choose the next zone, move it 5 cm in each direction, grow or shrink it, and delete it.
  - Through the hub, saving sends the whole list with the `etag` of the list it was edited from, and the hub does the checks and writes below.
  - Saving checks that the robot still uses this map and still has the zones as they were read, and refuses otherwise. A moved or resized zone is written as a new zone first; the old one is deleted only once the new one reads back from the robot. After saving, or when a write fails, the map shows the zones the robot really has, with a message saying what failed. If the robot or the server doesn't answer, or the server fails, the message says the zones may have been saved: reload the map to check.

If the map changes, or the screen resizes, while you draw or tap, the gesture is dropped, nothing is sent, and a message says the map changed; try again.

The dock is the green dot and the robot the blue one; the robot's position refreshes while it cleans. Through the hub, the T9's path in the current job is drawn as a thin blue line behind it. Each refresh reads only the points added since the last one.

## Notifications

When the app was built with a Firebase config ([Building](building.md#push-notifications)) and the [watcher](watcher.md) runs next to Bumper, the phone is told when a cleaning job finishes, with the area and the time, and when the robot stops on an error, with the error in words. The app asks for permission to notify on its first start, on Android 13 and later.

After an error the watcher waits five minutes and resumes the job, at most twice for each error, and each resume is a notification too. If the robot is still stuck on that error after the second try, a last notification says it needs you. A robot stuck with a low battery (an error about the battery, or under 20%) isn't resumed: a notification says it is stuck with low battery and needs you. If the robot wasn't in a state to resume when the resume was due (it had stopped, moved on to another job, or wasn't paused), a notification says so and that it needs you. A robot that went to recharge in the middle of the job moved on by itself, so its error is over with no notification. An error while the robot is on its charger is notified but never resumed, so the robot isn't pulled off the charger. An error the watcher already gave up on that comes back later in the job is notified again, with a notification that it needs you instead of another resume. A robot stuck on its way back to the dock is sent home again the same way, at most twice, with a notification each time. Each error is notified once per job, and the finish clears the job's problem notification. Stopping or sending the robot home yourself gives no notification.

Each push names its robot. Each robot's jobs have their own notifications, under the robot's name once the app has listed the robots. Error texts are Ecovacs ones; a ROIDMI error shows its code.

With the hub paired, a notification that needs you (stuck, low battery, not resumed, still stuck) then shows a picture of the map around the robot, about 4 × 4 m, with the robot ringed in red, and names its room and its 1 m square, such as `Kitchen · B10`. Squares count from A1 at the south-west corner of the rooms, letters going east and numbers going north. The picture comes from the hub, never through the push service. Without the hub in 15 s the notification stays text. The ROIDMI's picture needs its live pose from the last 2 minutes, which the robot posts while it moves; without one, its notification stays text too. The robot posts its pose every few seconds, with gaps of up to about 45 s, so the picture can show where it was a little while before.

A ROIDMI fault shows by name, in the notification and on Home, such as "Side brush stuck". The names come from the display texts of the robot's public MIoT spec, mostly the Chinese ones, which cover every fault. A code outside the spec shows as its number, such as "Error 26".

The picture's caption ends with the time the robot was at that spot, such as `Kitchen · B10 · at 14:26`, in the phone's own time format, so an old spot never looks current.

Tapping a notification opens the app on that robot, with a card on top that repeats what the notification said. For the kinds that can have a picture, with the hub paired, the app opens on the Map tab and rings in red where the robot was at the alert, beside the blue dot of where it is now; the card says when it was there. Other notifications open on Home. The card stays until you close it or press Back, and goes away when you pick another robot. If you have unsaved no-go zone changes on another robot, the app keeps that robot and the card asks you to save or discard them first. The phone keeps the pictures of its last 16 notifications, so away from home, where the hub can't be reached, the card shows the picture large, with a note that the hub is out of reach. It shows it at once, also while the hub is slow to answer, and also when the app wasn't running and no robot could be listed. Once the hub answers, the ring on the live map takes its place. The kept pictures show the floor plan, so they are deleted when the phone is unpaired or paired with another hub. When the hub no longer has the alert or its position, or no longer lists the robot, the card says that instead. Only the app's own notifications open a card.

When a ROIDMI stops answering for 10 minutes in the middle of a clean, a notification says it stopped answering and, when the hub knows it, when it was last seen, with the picture of the last place it was seen during that clean. It sits beside an error notification instead of replacing it, and only the robot answering after it clears it, whatever order the pushes arrive in. When it answers again with the clean still open, the notification goes away; a later silence in the same clean gets its own notification. A robot still stuck when it answers again sends its error again, with a fresh picture. When it answers again with the clean already over, the notification is replaced by one that says the clean ended while it wasn't answering, so it may not have finished: the robot can't tell a finished clean from one that died. A push of a kind this app doesn't know yet, from a newer hub, shows as "Robot needs attention".

These come with the version after 0.1.0-rc.4. On 0.1.0-rc.4, a ROIDMI clean that went silent gives no notification at all, not even a finish.

## Settings

Do-not-disturb (on or off, start and end), volume, continuous cleaning, advanced mode, TrueDetect, auto-empty, consumables with the life left and a reset (confirmed first, for after replacing the part), lifetime totals, schedules and the robot's network. Settings a robot does not report are hidden.

**App**, at the bottom: the app's version, and what it is connected through, **Hub** or **Bumper**, with that server's host name only.

**Paired phones**, when paired with the hub and at home: enter the LAN address, username and password to list the phones the hub knows, then **Revoke** one, after confirming. A revoked phone loses access at once; revoking this phone sends it back to pairing. Nothing typed here is kept but the LAN address; the username and password are forgotten when you tap **Done** or leave Settings.

Schedules live on the robot, so they run with the phone off. The switch next to a schedule turns it on or off. Tap a schedule to change its time, its days, and what it cleans: the whole home, or the rooms you pick from the map. Rooms can be picked only when the schedule belongs to the map the robot uses now; a schedule made for another map can still be switched to the whole home, and the editor says so. The editor also deletes it, after asking, and stays open, with nothing in it changeable, until the robot has taken the change. A schedule the robot lists without an id is shown but can't be switched or edited from the app. **Add schedule** starts a new one for the map in use: every day, the whole home. Each change rewrites only the fields you edited, even if the schedule was changed elsewhere since the app read it, and keeps everything else the robot stored with the schedule.
