# AA Bridge 1.4.3

Fixes found getting Android Auto onto a Suzuki XL7 (CarbitLink, 1024×600 panel) over the phone's
hotspot. Updates now come from `umarashidiqi/aabridge-xl7`.

## Android Auto no longer thinks the car is moving

AA Bridge acknowledged Android Auto's driving-status subscription but never sent a reading. With
nothing to go on, Android Auto assumes driving: its first-run setup ("Go to phone") was refused with
"not available while driving". AA Bridge now sends one UNRESTRICTED reading right after the
subscription. This was fixed once before (1a73271) and lost when the streaming path was restored.

CarbitLink gives no speed or gear, so this is not real detection: Android Auto will not restrict
anything while the car moves.

## Small screens get a smaller picture

Without a custom resolution, Android Auto now renders at the smallest of its sizes that covers the
car's panel. The XL7's 1024×600 gets 1280×720 instead of 1920×1080; a 1920×720 panel still gets
1080p. "Downscale to 720p" can still only make it smaller.

## "Android Auto isn't responding" after half a minute, not a minute

Android Auto's head unit server sometimes takes the connection and never answers until it is
restarted. After two silent attempts (about 35 s) the car now says so and the phone shows the
restart hint, instead of "Starting Android Auto…" for a full minute.

## The notification is posted only when it changes

Every connection update re-posted it, several times a second, and Android 15 dropped most of them.

## Xiaomi: where "Version" went

The setup hint now says what to do when Android Auto's Version row sits behind the navigation
buttons.
