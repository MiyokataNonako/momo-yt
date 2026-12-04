# MOMO-YT

An add-on for the MOMO app on Android. It plays a web video link that you share to it, on the phone and, through
MOMO, on the dashboard of an OMOWAY scooter. It only works together with MOMO.

This repository is the complete source of the add-on as released, offered under the GNU General Public License,
version 3 or (at your option) any later version. See `LICENSE`.

## What is here

| Folder | What it is |
|---|---|
| `plugin-youtube/` | The add-on itself |
| `plugin-api/` | The interface between MOMO and an add-on (compiled into the add-on) |
| `slot-player/` | The player that draws into the slot MOMO gives an add-on (compiled into the add-on) |

MOMO itself is a separate app and is not part of this repository or of this licence; the add-on talks to it
through the interface in `plugin-api/`.

## No warranty

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for details.

This project is not affiliated with, endorsed by or sponsored by OMOWAY or any video service.
