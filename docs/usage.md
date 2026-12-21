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

Pinch to zoom; drag with one finger to pan in **Rooms** and **Delete no-go** modes; double-tap to fit the whole map again. **Reload map** fetches it again. When the map cannot be loaded, the screen shows why, with a **Retry** button; when a reload fails, the map on screen stays and a message at the bottom says why.

- **Rooms:** tap rooms to select them, then **Clean selected**. The first tap of a double-tap also counts as a tap, so double-tapping a room toggles it. With one room selected, **Rename** gives it a name; names are kept on the phone, per map.
- **Zone:** drag a rectangle, then **Clean zone**.
- **No-go:** drag a rectangle, then **Add no-go zone**.
- **Delete no-go:** tap a no-go zone and confirm.

If the map changes, or the screen resizes, while you draw or tap, the gesture is dropped, nothing is sent, and a message says the map changed; try again.

The dock is the green dot and the robot the blue one; the robot's position refreshes while it cleans.

## Settings

Do-not-disturb (on or off, start and end), volume, continuous cleaning, advanced mode, TrueDetect, auto-empty, consumables with the life left and a reset (confirmed first, for after replacing the part), lifetime totals, schedules and the robot's network. Settings a robot does not report are hidden.

Schedules live on the robot, so they run with the phone off. The switch next to a schedule turns it on or off. Tap a schedule to change its time, its days, and what it cleans: the whole home, or the rooms you pick from the map. Rooms can be picked only when the schedule belongs to the map the robot uses now; a schedule made for another map can still be switched to the whole home, and the editor says so. The editor also deletes it, after asking, and stays open, with nothing in it changeable, until the robot has taken the change. A schedule the robot lists without an id is shown but can't be switched or edited from the app. **Add schedule** starts a new one for the map in use: every day, the whole home. Each change rewrites only the fields you edited, even if the schedule was changed elsewhere since the app read it, and keeps everything else the robot stored with the schedule.
