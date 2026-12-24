# Saturday Morning – catalog + capture helper

Builds `catalog/catalog.json`, the show/episode/link list the Fire TV app will read.
Needs only Python 3 and `adb`. Run everything from this folder.

## One-time Fire TV setup
1. Fire TV: Settings → My Fire TV → About → tap the device name 7 times (turns on Developer Options).
2. Settings → My Fire TV → Developer Options → turn **ADB debugging** on.
3. Find its IP: Settings → My Fire TV → About → Network.
4. On the Mac (same Wi-Fi): `python3 tools/catalog.py connect <IP>`, then accept the prompt on the TV.
5. `python3 tools/catalog.py detect` – confirms which streaming apps are installed.

## Per show
```bash
python3 tools/catalog.py add "SpongeBob SquarePants" --service netflix
```
Get episode links (URL or ID):
- **Netflix:** open the episode on netflix.com in a browser and paste the `/watch/<number>` URL.
  Then `fill "SpongeBob" 2 <first episode's number>` guesses the rest of the season (IDs are often, not always, consecutive).
- **Anything else:** `capture "SpongeBob"` walks through each episode and asks for a URL/ID.

## Verify before trusting
```bash
python3 tools/catalog.py probe netflix          # once per app: finds the launch format that works
python3 tools/catalog.py test "SpongeBob" S2E36 # launches it on the TV; answer y/n
python3 tools/catalog.py status                 # coverage per season
```
Guessed links stay marked unverified until `test` confirms them.
