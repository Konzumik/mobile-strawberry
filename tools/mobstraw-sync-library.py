#!/usr/bin/env python3
"""Sync the whole Strawberry library (not just playlists) to the phone over adb.

Pushes every local track under the music folder (see mobstraw-sync.py) that is missing on the phone or differs in size (e.g. after a tag rewrite or a
preview replaced by the full track), runs the media scanner, then refreshes playlists.json via mobstraw-sync.py.
Never deletes anything on the phone. Progress goes to stdout line by line (run it in the background with a log file).

  tools/mobstraw-sync-library.py            dry run: what would be pushed
  tools/mobstraw-sync-library.py --go       push
"""
import importlib.util
import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location('sync', os.path.join(HERE, 'mobstraw-sync.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


def main():
    go = '--go' in sys.argv
    songs, _ = m.read_db()
    local = sorted({p for r in songs.values() if (p := m.local_path(r['url']))
                    and p.startswith(m.MUSIC + os.sep) and os.path.exists(p)})
    have = m.phone_files()
    todo = [f for f in local if have.get(f'{m.PHONE_MUSIC}/{m.rel(f)}') != os.path.getsize(f)]
    total = sum(os.path.getsize(f) for f in todo)
    print(f'collection: {len(local)} tracks, to push: {len(todo)} ({m.gb(total)})', flush=True)
    if not go:
        return
    done = 0
    t0 = time.time()
    for i, f in enumerate(todo, 1):
        m.adb('push', '-q', f, f'{m.PHONE_MUSIC}/{m.rel(f)}', stdout=subprocess.DEVNULL)
        done += os.path.getsize(f)
        speed = done / max(1, time.time() - t0)
        left = (total - done) / max(1, speed)
        print(f'[{i}/{len(todo)}] {m.gb(done)}/{m.gb(total)} {speed / 2**20:.1f} MB/s ~{left / 60:.0f} min | {m.rel(f)}',
              flush=True)
    if todo:
        print('scanning music on the phone...', flush=True)
        sdk = int(m.adb('shell', 'getprop', 'ro.build.version.sdk', capture_output=True).stdout.strip() or 0)
        if sdk >= 29:
            m.adb('shell', 'content', 'call', '--uri', 'content://media', '--method', 'scan_volume',
                  '--arg', 'external_primary', stdout=subprocess.DEVNULL)
    subprocess.run([sys.executable, os.path.join(HERE, 'mobstraw-sync.py'), '--only-json'], check=True)
    print('done', flush=True)


if __name__ == '__main__':
    main()
