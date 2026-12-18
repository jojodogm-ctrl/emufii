#!/usr/bin/env python3
import argparse
import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile

PIN = 'e8c42467964da77011f7da93a06f9e0a72ca868f'
ROOT = pathlib.Path(__file__).resolve().parent.parent

def run(*args, **kwargs):
    subprocess.run([str(a) for a in args], check=True, **kwargs)

def check_bundle(source, bundle, personal):
    if not personal or (source / '.git').exists() or bundle['format'] != 1 or bundle['revisions']['dolphin'] != PIN:
        raise SystemExit('Expected the prepared Dolphin release sources')
    prefix = 'native/cores/dolphin/patches/'
    expected = {name: digest for name, digest in bundle['patches'].items() if name.startswith(prefix)}
    actual = {prefix + p.name: hashlib.sha256(p.read_bytes().replace(b'\r\n', b'\n')).hexdigest()
              for p in (ROOT / 'patches').glob('*.patch')}
    if not actual or actual != expected:
        raise SystemExit('Bundled Dolphin patches differ from the project')

def player_keys(source, build, prepared):
    repo = ROOT.parents[2]
    recipe = repo / 'tools/dolphin-personal'
    revision = hashlib.sha256((recipe / 'overlay.sha256').read_bytes()).hexdigest()[:16]
    overlay = build / ('player-' + revision)
    mapping = overlay.with_suffix('.json')
    with tempfile.TemporaryDirectory(dir=build) as temp:
        candidate = pathlib.Path(temp) / 'mapping.json'
        check = ['--check'] if overlay.exists() else []
        if prepared:
            check.append('--prepared')
        run(sys.executable, '-I', '-B', recipe / 'prepare.py', source, repo, overlay, *check, '--vfs', candidate)
        if not mapping.exists() or mapping.read_bytes() != candidate.read_bytes():
            candidate.replace(mapping)
    return f' -DEMUFII_PLAYER_KEYS=1 -ivfsoverlay "{mapping.as_posix()}"'

def checkout(source, build):
    if not (source / '.git').exists():
        run('git', 'init', source)
        run('git', '-C', source, 'remote', 'add', 'origin', 'https://github.com/dolphin-emu/dolphin.git')
        run('git', '-C', source, 'fetch', '--depth', '1', 'origin', PIN)
        run('git', '-C', source, '-c', 'core.autocrlf=false', 'checkout', '--detach', PIN)
    head = subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip()
    if head != PIN:
        raise SystemExit(f'{source}: expected Dolphin {PIN}, found {head}')
    for patch in sorted((ROOT / 'patches').glob('*.patch')):
        normalized = build / patch.name
        normalized.write_bytes(patch.read_bytes().replace(b'\r\n', b'\n'))
        reverse = subprocess.run(['git', '-C', str(source), 'apply', '--reverse', '--check', str(normalized)],
                                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if reverse.returncode:
            run('git', '-C', source, 'apply', normalized)
    modules = subprocess.check_output(['git', '-C', str(source), 'config', '--file', '.gitmodules',
                                       '--get-regexp', r'^submodule\..*\.path$'], text=True)
    excluded = {'Externals/Qt', 'Externals/FFmpeg-bin', 'Externals/SDL/SDL', 'Externals/mGBA/mgba', 'Externals/gtest'}
    paths = [line.split(' ', 1)[1] for line in modules.splitlines() if line.split(' ', 1)[1] not in excluded]
    run('git', '-C', source, '-c', 'core.autocrlf=false', 'submodule', 'update', '--init', '--recursive', '--depth', '1', '--', *paths)

def build():
    p = argparse.ArgumentParser()
    for name in ('source', 'build', 'ndk', 'cmake', 'ninja'):
        p.add_argument('--' + name, required=True, type=pathlib.Path)
    p.add_argument('--jobs', type=int, default=6)
    p.add_argument('--no-companion', action='store_true')
    p.add_argument('--player-keys', action='store_true')
    a = p.parse_args()
    # SDK junctions must resolve identically for Gradle and standalone builds.
    for name in ('ndk', 'cmake', 'ninja'):
        setattr(a, name, getattr(a, name).resolve())
    source = a.source.resolve()
    a.build.mkdir(parents=True, exist_ok=True)
    marker = source.parent / 'android-core-sources.json'
    prepared = marker.is_file()
    if prepared:
        check_bundle(source, json.loads(marker.read_bytes()), a.player_keys)
    else:
        checkout(source, a.build)
    flags = dict(EMUFII_EMBEDDED='ON', EMUFII_LOCKSTEP_HARNESS_DIR=str(ROOT / 'harness'),
                 CMAKE_BUILD_TYPE='Release', ANDROID_ABI='arm64-v8a', ANDROID_PLATFORM='android-31',
                 ANDROID_STL='c++_static', CMAKE_MAKE_PROGRAM=str(a.ninja),
                 CMAKE_TOOLCHAIN_FILE=str(a.ndk / 'build/cmake/android.toolchain.cmake'),
                 USE_SYSTEM_LIBS='OFF', ENABLE_VULKAN='ON', ENABLE_EGL='ON')
    for name in ('ENABLE_QT', 'ENABLE_NOGUI', 'ENABLE_HEADLESS', 'ENABLE_X11',
                 'ENABLE_TESTS', 'ENABLE_CLI_TOOL', 'USE_UPNP', 'ENABLE_ALSA', 'ENABLE_PULSEAUDIO',
                 'ENABLE_CUBEB', 'ENABLE_LLVM', 'USE_DISCORD_PRESENCE', 'USE_MGBA', 'ENABLE_AUTOUPDATE',
                 'USE_RETRO_ACHIEVEMENTS', 'ENABLE_ANALYTICS', 'ENCODE_FRAMEDUMPS', 'ENABLE_SDL',
                 'ENABLE_HWDB', 'ENABLE_EVDEV'):
        flags[name] = 'OFF'
    # No build path in the library: __FILE__ and debug info name these roots instead.
    roots = ((source.parent, 'emufii-cores'), (a.build.resolve(), 'emufii-cores/dolphin-android'),
             (ROOT.parents[2], 'emufii'), (a.ndk, 'ndk'))
    # Clang uses the last matching prefix, even when it ends inside a directory name.
    roots = sorted(roots, key=lambda item: len(item[0].as_posix()))
    maps = ' '.join(f'"-f{kind}-prefix-map={path.as_posix()}={name}"'
                    for path, name in roots for kind in ('file', 'debug', 'macro'))
    for language in ('C', 'CXX', 'ASM'):
        flags[f'CMAKE_{language}_FLAGS'] = maps
    flags['EMUFII_NO_COMPANION'] = 'ON' if a.no_companion else 'OFF'
    if a.player_keys:
        flags['CMAKE_CXX_FLAGS'] += player_keys(source, a.build.resolve(), prepared)
    flags['CMAKE_DISABLE_FIND_PACKAGE_Git'] = 'ON' if prepared else 'OFF'
    if prepared:
        flags.update(DOLPHIN_WC_REVISION=PIN, DOLPHIN_WC_DESCRIBE=PIN[:7], DOLPHIN_WC_BRANCH='HEAD')
    run(a.cmake, '-S', source, '-B', a.build, '-G', 'Ninja', *[f'-D{k}={v}' for k, v in flags.items()])
    run(a.cmake, '--build', a.build, '--target', 'emufii_dolphin', '-j', a.jobs)
    if a.player_keys:
        run(sys.executable, '-I', '-B', ROOT.parents[2] / 'tools/cleanroom/check_dolphin_keys.py',
            '--prepared' if prepared else source / 'Source/Core/Core/IOS/IOSC.cpp',
            a.build / 'emufii-lib/libemufii_dolphin.so')

if __name__ == '__main__':
    build()
