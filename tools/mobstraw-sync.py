#!/usr/bin/env python3
"""Wired sync from Strawberry to the phone, until the Wi-Fi sync exists.

Exports playlists, play counts and lyrics from Strawberry's database into playlists.json
and pushes the music files of the chosen playlists to /sdcard/Music over adb,
keeping the folder layout of your music folder (XDG Music folder; --music DIR or
MOBSTRAW_MUSIC to override).

  tools/mobstraw-sync.py --list              playlists with their sizes
  tools/mobstraw-sync.py Chill "Road trip"   push these playlists (asks before copying)
  tools/mobstraw-sync.py --all               push every local playlist
  tools/mobstraw-sync.py --only-json         refresh playlists.json, copy no music
  tools/mobstraw-sync.py -s SERIAL ...       pick the phone when several are plugged in
"""
import argparse
import datetime
import json
import os
import shlex
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import urllib.parse

DB = os.path.expanduser('~/.local/share/strawberry/strawberry/strawberry.db')


def music_dir():
    """The PC music folder: --music DIR, else $MOBSTRAW_MUSIC, else the XDG Music folder, else ~/Music."""
    for i, a in enumerate(sys.argv):
        if a == '--music' and i + 1 < len(sys.argv):
            return os.path.abspath(os.path.expanduser(sys.argv[i + 1]))
        if a.startswith('--music='):
            return os.path.abspath(os.path.expanduser(a.split('=', 1)[1]))
    if os.environ.get('MOBSTRAW_MUSIC'):
        return os.path.abspath(os.path.expanduser(os.environ['MOBSTRAW_MUSIC']))
    try:
        xdg = subprocess.run(['xdg-user-dir', 'MUSIC'], capture_output=True, text=True, timeout=5).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        xdg = ''
    return xdg if xdg and xdg != os.path.expanduser('~') else os.path.expanduser('~/Music')


MUSIC = music_dir()
PHONE_MUSIC = '/sdcard/Music'
PHONE_JSON = '/sdcard/Android/data/dev.konzumik.mobstraw/files/playlists.json'


def local_path(url):
    return urllib.parse.unquote(url[7:]) if url and url.startswith('file://') else None


def rel(path):
    """Path relative to MUSIC, the same one the phone gets under /sdcard/Music."""
    return os.path.relpath(path, MUSIC) if path.startswith(MUSIC + os.sep) else os.path.join('Other', os.path.basename(path))


def read_db():
    # Work on a copy: Strawberry keeps the database open and we never want to touch the original.
    with tempfile.TemporaryDirectory() as tmp:
        copy = os.path.join(tmp, 'strawberry.db')
        shutil.copy2(DB, copy)
        db = sqlite3.connect(copy)
        db.row_factory = sqlite3.Row
        songs = {r['rowid']: r for r in db.execute('select rowid, * from songs where unavailable = 0')}
        playlists = []
        for p in db.execute('select rowid, name, is_favorite from playlists order by ui_order'):
            items = []
            for r in db.execute('select * from playlist_items where playlist = ? order by rowid', (p['rowid'],)):
                items.append(songs.get(r['collection_id']) if r['type'] == 2 and r['collection_id'] in songs else r)
            playlists.append((p['name'], bool(p['is_favorite']), items))
        db.close()
    return songs, playlists


def song_json(r):
    path = local_path(r['url'])
    return {
        'path': rel(path) if path else '',
        'title': r['title'] or '',
        'artist': r['artist'] or '',
        'local': bool(path),
    }


def extra_json(r):
    o = song_json(r)
    del o['local']
    o.update(
        album=r['album'] or '', albumartist=r['albumartist'] or '',
        year=max(r['year'] or 0, 0), track=max(r['track'] or 0, 0), bitrate=max(r['bitrate'] or 0, 0),
        plays=r['playcount'] or 0, samplerate=max(r['samplerate'] or 0, 0), bitdepth=max(r['bitdepth'] or 0, 0),
    )
    if r['lyrics']:
        o['lyrics'] = r['lyrics']
    # an .lrc file next to the track wins over everything else on the phone
    path = local_path(r['url'])
    lrc = path and os.path.splitext(path)[0] + '.lrc'
    if lrc and os.path.isfile(lrc):
        with open(lrc, encoding='utf-8', errors='replace') as f:
            o['lrc'] = f.read()
    return o


def adb(*args, **kw):
    return subprocess.run(['adb', *args], check=True, text=True, **kw)


def phone_files():
    out = adb('shell', f'find {PHONE_MUSIC} -type f -exec stat -c "%s|%n" {{}} + 2>/dev/null', capture_output=True).stdout
    return {line.split('|', 1)[1]: int(line.split('|', 1)[0]) for line in out.splitlines() if '|' in line}


def gb(n):
    return f'{n / 1024 ** 3:.2f} GB' if n >= 1024 ** 3 else f'{n / 1024 ** 2:.0f} MB'


def main():
    ap = argparse.ArgumentParser(description='Wired sync from Strawberry to Mobile Strawberry over adb')
    ap.add_argument('playlists', nargs='*', help='names of the playlists whose music to push to the phone')
    ap.add_argument('--list', action='store_true', help='list playlists with their sizes')
    ap.add_argument('--all', action='store_true', help='push every local playlist')
    ap.add_argument('--only-json', action='store_true', help='only refresh playlists.json, copy no music')
    ap.add_argument('-y', '--yes', action='store_true', help='do not ask for confirmation')
    ap.add_argument('--music', metavar='DIR', help='music folder on the PC (default: $MOBSTRAW_MUSIC, else the XDG Music folder)')
    ap.add_argument('-s', '--serial', default=os.environ.get('ANDROID_SERIAL'), help='phone serial when several devices are connected (see adb devices)')
    a = ap.parse_args()
    if a.serial:
        os.environ['ANDROID_SERIAL'] = a.serial

    songs, playlists = read_db()

    def files_of(items):
        paths = (local_path(r['url']) for r in items)
        return sorted({p for p in paths if p and os.path.exists(p)})

    if a.list:
        for name, fav, items in playlists:
            files = files_of(items)
            size = sum(os.path.getsize(f) for f in files)
            note = f'{len(files)} files, {gb(size)}' if files else 'streamed (Spotify), no files'
            print(f'{"★" if fav else " "} {name:<60} {len(items):>4} tracks  {note}')
        return

    names = {p[0] for p in playlists}
    unknown = [n for n in a.playlists if n not in names]
    if unknown:
        sys.exit(f'No such playlists: {", ".join(unknown)}. See tools/mobstraw-sync.py --list')

    export = {
        'exported': datetime.datetime.now().isoformat(timespec='seconds'),
        'library': [extra_json(r) for r in songs.values() if local_path(r['url'])],
        'playlists': [{'name': n, 'favorite': fav, 'items': [song_json(r) for r in items]} for n, fav, items in playlists],
    }

    chosen = [p for p in playlists if a.all or p[0] in a.playlists]
    if chosen and not a.only_json:
        wanted = sorted({f for _, _, items in chosen for f in files_of(items)})
        have = phone_files()
        todo = [f for f in wanted if have.get(f'{PHONE_MUSIC}/{rel(f)}') != os.path.getsize(f)]
        size = sum(os.path.getsize(f) for f in todo)
        print(f'Playlists: {len(chosen)}, files: {len(wanted)}, already on the phone: {len(wanted) - len(todo)}, to push: {len(todo)} ({gb(size)})')
        if todo and not a.yes and input('Push them? [y/N] ').strip().lower() not in ('y', 'yes'):
            sys.exit('Cancelled.')
        for i, f in enumerate(todo, 1):
            print(f'[{i}/{len(todo)}] {rel(f)}')
            adb('push', '-q', f, f'{PHONE_MUSIC}/{rel(f)}', stdout=subprocess.DEVNULL)
        if todo:
            # Files pushed over adb stay hidden from apps until the media scanner reads them.
            print('Scanning music on the phone...')
            sdk = int(adb('shell', 'getprop', 'ro.build.version.sdk', capture_output=True).stdout.strip() or 0)
            if sdk >= 29:
                adb('shell', 'content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary', stdout=subprocess.DEVNULL)
            else:
                for f in todo:
                    uri = 'file://' + urllib.parse.quote(f'{PHONE_MUSIC}/{rel(f)}')
                    adb('shell', f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d {shlex.quote(uri)}', stdout=subprocess.DEVNULL)

    with tempfile.NamedTemporaryFile('w', suffix='.json', delete=False, encoding='utf-8') as tmp:
        json.dump(export, tmp, ensure_ascii=False)
    try:
        adb('shell', 'mkdir', '-p', os.path.dirname(PHONE_JSON))
        adb('push', '-q', tmp.name, PHONE_JSON, stdout=subprocess.DEVNULL)
    finally:
        os.unlink(tmp.name)
    print(f'playlists.json on the phone: {len(export["playlists"])} playlists, {len(export["library"])} tracks in the collection.')
    print('Open Mobile Strawberry, it picks up the changes by itself.')


if __name__ == '__main__':
    main()
