# Controller Keyboard

A client-side Fabric mod (Minecraft 1.21.1) that shows an on-screen keyboard whenever a menu has a
text box, so you can play with only a controller. It disappears when you leave the menu.

## What it does

- **Auto shows** on any screen with a visible text box: chat, anvil rename, creative search tab,
  world name, server address, command blocks, etc. Sign and book editing screens are handled too.
- **Auto hides** when the screen closes, or when the text box goes away (e.g. switching creative tabs).
- The keys are real buttons, so they work with the d-pad / focus navigation, a virtual cursor, or a mouse.
- Layout: letters, numbers, a `?123` symbol layer (every printable ASCII character is reachable),
  Shift (tap = next letter, tap twice = Caps), Backspace, Enter, Space, Left/Right cursor, Tab
  (command auto-complete in chat) and Hide.

## Move and resize (per UI)

- Drag the **`:: drag to move ::`** bar at the top of the keyboard to move it anywhere.
- Drag the **`+`** grip in the bottom-right corner to resize it.
- **Reset** (top right of the keyboard) puts the current UI back to the automatic layout.
- Each UI remembers its own position and size, saved in `config/controllerkeys.json`. Sizes are stored as
  fractions of the screen, so they survive GUI scale and window size changes. Screens are keyed by their
  class name (shown as `net.minecraft.class_...` for vanilla screens, which is normal).

## Showing / hiding while inside a UI

- Press **Hide** on the keyboard (or **F9**) and a small **Keys** button appears where the keyboard was.
  Click it (or press F9) to bring the keyboard back.
- **F8** turns the whole mod on or off, even from inside a menu. A toast tells you which state it is in.

## Keybinds (Options > Controls > Key Binds > Controller Keyboard)

| Action | Default | Notes |
| --- | --- | --- |
| Enable / Disable On-Screen Keyboard | `F8` | Saved. Disabled = fully off, use a normal keyboard. |
| Show / Hide Keyboard On This Screen | `F9` | Also forces the keyboard onto screens where it wasn't detected (some modded UIs). |

Both work while a menu is open. If your controller mod can't send keybinds inside menus, use the on-screen
**Hide** and **Keys** buttons instead.

## Building the jar

**Easiest: GitHub (no local setup).** Upload this project to a GitHub repo and open the **Actions** tab. The
`build` workflow (re-runs on every commit) attaches the jar to the run as `controller-keyboard-jar`.

**Locally:** install JDK 21 and Gradle 8.12+, then run `gradle build` in this folder. The jar is in `build/libs/`
(use `controller-keyboard-1.0.0.jar`, not the `-sources` one).

If Gradle complains that a version doesn't exist, change `fabric_version` in `gradle.properties` to a current
`+1.21.1` build from https://modrinth.com/mod/fabric-api/versions.

## Installing

Drop the jar into the `mods` folder of your Cobbleverse profile (remove any older copy first). It needs
Fabric API and Minecraft 1.21.1. It is client-only, so the server doesn't need it.
