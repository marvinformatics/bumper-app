---
title: Using the app
nav_order: 2
---

# Using the app

Back steps out one level at a time: it cancels a connection edit, clears the drawn rectangle, returns the map to **Rooms** (keeping the rooms you picked there), clears that room selection, then goes to **Home**; on **Home** it closes the app.

## Connect

1. Enter the Bumper server URL, starting with `http://` or `https://`.
2. If the server sits behind HTTP basic auth, enter the user and password; otherwise leave them empty. With an `http://` URL the app warns that the credentials would travel unencrypted.
3. Tap **Connect** and pick a robot from the list the server returns.

The app remembers the server and the robot in its private storage. The pencil at the top switches server or robot.

## Home

- The card shows what the robot is doing (cleaning, paused, returning to dock, charging, docked, idle), its battery, the area and time of the current job, and any error codes.
- **Clean all**, **Pause** or **Resume**, **Stop**, **Return to dock** and **Locate** (the robot plays a sound).
- Quick settings: suction (quiet, standard, max, max+), water flow (1 to 4, only while the mop is attached) and passes (1 or 2).

The status refreshes every few seconds while the app is open.

## Map

Pinch to zoom; drag with one finger to pan in **Rooms** mode, and in **No-go** mode away from a zone; double-tap to fit the whole map again. **Reload map** fetches it again. When the map cannot be loaded, the screen shows why, with a **Retry** button; when a reload fails, the map on screen stays and a message at the bottom says why.

- **Rooms:** tap rooms to select them, then **Clean selected**. The first tap of a double-tap also counts as a tap, so double-tapping a room toggles it. With one room selected, **Rename** gives it a name; names are kept on the phone, per map.
- **Zone:** drag a rectangle, then **Clean zone**.
- **No-go:** edit the no-go zones, then **Save** to write them to the robot, or **Cancel** (or Back) to drop the edits. Switching to another mode drops them too; switching tabs or rotating the phone keeps them.
  - Drag a zone to move it. Tap a zone to choose it, then drag one of its corner handles to resize it.
  - **Add zone** puts a 1 m square in the middle of the view; **Delete zone** removes the chosen zone after you confirm.
  - Zones move and resize in 5 cm steps (one map cell), stay on the map, and are never smaller than 30 cm a side.
  - A zone that isn't an upright rectangle is drawn dashed: it can be deleted but not moved or resized.
  - With a screen reader, the map announces how many zones there are and which one is chosen, and offers actions to choose the next zone, move it 5 cm in each direction, grow or shrink it, and delete it.
  - Saving checks that the robot still uses this map and still has the zones as they were read, and refuses otherwise. A moved or resized zone is written as a new zone first; the old one is deleted only once the new one reads back from the robot. After saving, or when a write fails, the map shows the zones the robot really has, with a message saying what failed. If the robot or the server doesn't answer, or the server fails, the message says the zones may have been saved: reload the map to check.

If the map changes, or the screen resizes, while you draw or tap, the gesture is dropped, nothing is sent, and a message says the map changed; try again.

The dock is the green dot and the robot the blue one; the robot's position refreshes while it cleans.

## Notifications

When the app was built with a Firebase config ([Building](building.md#push-notifications)) and the [watcher](watcher.md) runs next to Bumper, the phone is told when a cleaning job finishes, with the area and the time, and when the robot stops on an error, with the error in words. The app asks for permission to notify on its first start, on Android 13 and later.

After an error the watcher waits five minutes and resumes the job, at most twice for each error, and each resume is a notification too. If the robot is still stuck on that error after the second try, a last notification says it needs you. A robot stuck with a low battery (an error about the battery, or under 20%) isn't resumed: a notification says it is stuck with low battery and needs you. If the robot wasn't in a state to resume when the resume was due (it had stopped, moved on to another job, or wasn't paused), a notification says so and that it needs you. A robot that went to recharge in the middle of the job moved on by itself, so its error is over with no notification. An error while the robot is on its charger is notified but never resumed, so the robot isn't pulled off the charger. An error the watcher already gave up on that comes back later in the job is notified again, with a notification that it needs you instead of another resume. A robot stuck on its way back to the dock is sent home again the same way, at most twice, with a notification each time. Each error is notified once per job, and the finish clears the job's problem notification. Stopping or sending the robot home yourself gives no notification.

## Settings

Do-not-disturb (on or off, start and end), volume, continuous cleaning, advanced mode, TrueDetect, auto-empty, consumables with the life left and a reset (confirmed first, for after replacing the part), lifetime totals, schedules and the robot's network. Settings a robot does not report are hidden.

Schedules live on the robot, so they run with the phone off. The switch next to a schedule turns it on or off. Tap a schedule to change its time, its days, and what it cleans: the whole home, or the rooms you pick from the map. Rooms can be picked only when the schedule belongs to the map the robot uses now; a schedule made for another map can still be switched to the whole home, and the editor says so. The editor also deletes it, after asking, and stays open, with nothing in it changeable, until the robot has taken the change. A schedule the robot lists without an id is shown but can't be switched or edited from the app. **Add schedule** starts a new one for the map in use: every day, the whole home. Each change rewrites only the fields you edited, even if the schedule was changed elsewhere since the app read it, and keeps everything else the robot stored with the schedule.
