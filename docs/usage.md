# Usage guide

This assumes the app is set up. If it shows "Finish setup", go to the
[setup guide](../README.md#setup-guide).

## Every day

You do nothing. When nobody has pressed a remote button for the chosen time, a countdown appears
over whatever is playing. Press any button to keep watching: the countdown goes away and the time
starts again. Volume and power keys keep their normal function and also cancel it.

If nobody presses anything, the TV goes to standby.

## Settings

Move up and down between the rows, and change a value with left and right. Changes are saved at
once. The left side shows the clock time at which the TV will turn off.

| Setting | Values | Default |
| --- | --- | --- |
| Turn off after | Off, 5 min to 8 h | Off |
| Countdown | 15 s to 10 min, shorter than the turn-off time | 2 min |
| Sound | Off, Chime, Marimba, Sleepy | Chime |

If Android's `attentive_timeout` was already set on the TV, "Turn off after" starts from that
value instead of Off.

### More settings

| Setting | Values | Default |
| --- | --- | --- |
| Theme | Night, Graphite, Forest, Plum, Ember | Night |
| Position | Top right, Top left, Top centre, Bottom right, Bottom left | Top right |
| Size | Small, Medium, Large | Small |
| Background | 20% to 100% opaque | 60% |
| Final seconds | Last 5 s to 1 min | Last 10 s |
| Ticking | Off, On | Off |
| Screen dims | Off, On | On |
| Fallback if this app stops | Off, +1 to +30 min | +5 min |

- **Final seconds** sets when the second sound plays and the countdown turns orange. Ticking and
  dimming, if on, run over the same time.
- **Fallback if this app stops** is how much later Android turns the TV off by itself if Nod Off
  is not running.
- While a row under Appearance or Ending is selected, the real countdown is shown over a sample
  picture. Under Ending it plays the final seconds in a loop, with sound.

  ![Ending settings with the live countdown preview](screenshots/live-preview.png)

## Trying it out

"Test countdown" runs a 15 second countdown that looks and sounds like the real one. At zero it
shows "Test over" on a dark screen and comes back. The TV stays on.

## Good to know

- Only remote button presses count. Someone who watches a long film without touching the remote
  gets the countdown.
- Sounds follow the TV volume.
- In standby the TV may leave the network, so adb may not reach it until it is turned on.
- After an uninstall the permissions are gone and setup starts over.
