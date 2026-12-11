#!/usr/bin/env python3
"""Exercise the production atomic rename and read-only descriptor helpers on Linux."""
import ctypes
import errno
import os
import stat
from pathlib import Path
import subprocess
import sys
import tempfile
import threading


def main():
    repository = Path(__file__).resolve().parent.parent
    source = repository / 'app/src/main/cpp/modify_fs.cpp'
    checks = 0

    def check(condition, message):
        nonlocal checks
        checks += 1
        if not condition:
            raise AssertionError(message)

    with tempfile.TemporaryDirectory(prefix='modify-native-test-') as workspace:
        library = Path(workspace) / 'libmodify_fs_host.so'
        subprocess.run([
            os.environ.get('CXX', 'g++'), '-std=c++17', '-Wall', '-Wextra', '-Werror',
            '-DMODIFY_FS_HOST_TEST', '-shared', '-fPIC', str(source), '-o', str(library)
        ], check=True)
        native = ctypes.CDLL(str(library))
        rename = native.modify_rename_noreplace
        rename.argtypes = [ctypes.c_char_p, ctypes.c_char_p]
        rename.restype = ctypes.c_int
        cloexec_flag = native.modify_close_on_exec_flag
        cloexec_flag.argtypes = []
        cloexec_flag.restype = ctypes.c_int
        is_cloexec = native.modify_is_close_on_exec
        is_cloexec.argtypes = [ctypes.c_int]
        is_cloexec.restype = ctypes.c_int
        owned_open = native.modify_open_owned
        owned_open.argtypes = [ctypes.c_char_p, ctypes.c_int]
        owned_open.restype = ctypes.c_int
        check(cloexec_flag() > 0 and cloexec_flag() == os.O_CLOEXEC, 'native ABI close-on-exec flag')
        check(is_cloexec(-1) == -errno.EBADF, 'invalid descriptor fails without mutation')
        # Python os.open enables CLOEXEC itself (PEP 446). Use libc.open so this checks the
        # production flag, including a control descriptor that must survive exec without it.
        libc = ctypes.CDLL(None, use_errno=True)
        raw_open = libc.open
        raw_open.argtypes = [ctypes.c_char_p, ctypes.c_int, ctypes.c_int]
        raw_open.restype = ctypes.c_int
        probe = Path(workspace) / 'descriptor-probe'
        probe.write_bytes(b'probe')
        for should_close in (False, True):
            flags = os.O_RDONLY | (cloexec_flag() if should_close else 0)
            raw_descriptor = raw_open(os.fsencode(probe), flags, 0)
            check(raw_descriptor >= 0, 'raw descriptor opened')
            try:
                check(is_cloexec(raw_descriptor) == int(should_close), 'read-only native flag check')
                child = subprocess.run([
                    sys.executable, '-c',
                    'import os,sys\n'
                    'try: os.fstat(int(sys.argv[1]))\n'
                    'except OSError: print("closed")\n'
                    'else: print("inherited")\n',
                    str(raw_descriptor)
                ], close_fds=False, capture_output=True, text=True, check=True, timeout=10)
                check(child.stdout.strip() == ('closed' if should_close else 'inherited'),
                      'atomic open flag governs descriptor inheritance across exec')
                check(is_cloexec(raw_descriptor) == int(should_close), 'queries never change descriptor flags')
            finally:
                os.close(raw_descriptor)
            check(is_cloexec(raw_descriptor) == -errno.EBADF, 'closed descriptor returns EBADF')
        cache = Path(workspace) / 'cache'
        cache.mkdir()
        cache_descriptor = owned_open(os.fsencode(cache), 1)
        check(cache_descriptor >= 0, 'trusted cache root opened')
        try:
            def entry(name):
                return f'/proc/self/fd/{cache_descriptor}/{name}'.encode('utf-8')

            check(is_cloexec(cache_descriptor) == 1 and stat.S_ISDIR(os.fstat(cache_descriptor).st_mode),
                  'owned cache directory is close-on-exec')
            child = subprocess.run([
                sys.executable, '-c',
                'import os,sys\n'
                'try: os.fstat(int(sys.argv[1]))\n'
                'except OSError: print("closed")\n'
                'else: print("inherited")\n', str(cache_descriptor)
            ], close_fds=False, capture_output=True, text=True, check=True, timeout=10)
            check(child.stdout.strip() == 'closed', 'owned directory never survives exec')
            (cache / 'directory').mkdir()
            nested = owned_open(entry('directory'), 2)
            check(nested >= 0 and is_cloexec(nested) == 1, 'anchored directory opened atomically')
            os.close(nested)
            name = '中文📁檔案.txt'
            created = owned_open(entry(name), 4)
            check(created >= 0 and is_cloexec(created) == 1, 'exclusive UTF-8 file opened atomically')
            try:
                check(stat.S_IMODE(os.fstat(created).st_mode) == 0o600, 'new file stays owner-only')
                os.write(created, b'original payload')
            finally:
                os.close(created)
            check(owned_open(entry(name), 4) == -errno.EEXIST, 'exclusive create cannot overwrite')
            read = owned_open(entry(name), 3)
            check(read >= 0 and is_cloexec(read) == 1, 'read file opened atomically')
            try:
                check(os.read(read, 100) == b'original payload', 'existing contents remain intact')
            finally:
                os.close(read)
            (cache / 'link').symlink_to(cache / name)
            (cache / 'dir-link').symlink_to(cache / 'directory', target_is_directory=True)
            check(owned_open(entry('link'), 3) == -errno.ELOOP, 'file symlink rejected')
            check(owned_open(entry('dir-link'), 2) in (-errno.ELOOP, -errno.ENOTDIR), 'directory symlink rejected')
            check(owned_open(entry(name), 2) == -errno.ENOTDIR, 'file cannot become directory anchor')
            check(owned_open(entry('directory'), 3) == -errno.EINVAL, 'read-only file open rejects directories')
            os.mkfifo(cache / 'fifo')
            check(owned_open(entry('fifo'), 3) == -errno.EINVAL, 'FIFO rejected without blocking')
            check(owned_open(os.fsencode(cache / name), 3) == -errno.EINVAL, 'file open requires anchored parent')
            check(owned_open(entry('../outside'), 4) == -errno.EINVAL, 'create rejects parent traversal')
            check(owned_open(os.fsencode(cache), 0) == -errno.EINVAL, 'storage root cannot be redirected')
            check(owned_open(None, 1) == -errno.EINVAL and owned_open(entry(name), 99) == -errno.EINVAL,
                  'unknown mode and missing root rejected')
            before = len(os.listdir('/proc/self/fd'))
            for _ in range(40):
                assert owned_open(entry('directory'), 3) == -errno.EINVAL
            check(len(os.listdir('/proc/self/fd')) == before, 'failed fstat type check closes every opened FD')
        finally:
            os.close(cache_descriptor)
        directory = Path(workspace) / 'files'
        directory.mkdir()
        descriptor = os.open(directory, os.O_RDONLY | os.O_DIRECTORY)
        try:
            def anchored(name):
                return f'/proc/self/fd/{descriptor}/{name}'.encode('utf-8')

            (directory / 'source.txt').write_text('original', encoding='utf-8')
            check(rename(anchored('source.txt'), anchored('target.txt')) == 0, 'ordinary rename')
            check(not (directory / 'source.txt').exists()
                  and (directory / 'target.txt').read_text(encoding='utf-8') == 'original', 'data preserved')
            (directory / 'source.txt').write_text('new', encoding='utf-8')
            check(rename(anchored('source.txt'), anchored('target.txt')) == -errno.EEXIST, 'occupied target denied')
            check((directory / 'source.txt').read_text(encoding='utf-8') == 'new'
                  and (directory / 'target.txt').read_text(encoding='utf-8') == 'original', 'no clobber on error')
            original, destination = '中文📁來源.txt', '中文🧪目標.txt'
            (directory / original).write_text('UTF-8 four-byte names', encoding='utf-8')
            check(rename(anchored(original), anchored(destination)) == 0
                  and (directory / destination).read_text(encoding='utf-8') == 'UTF-8 four-byte names', 'Unicode byte paths')
            (directory / 'folder').mkdir()
            (directory / 'folder-target').mkdir()
            check(rename(anchored('folder'), anchored('folder-target')) == -errno.EEXIST, 'directory target denied')
            invalid_paths = [
                None, b'/tmp/elsewhere', anchored('../bad'), anchored('nested/file'),
                anchored('.'), anchored('..'), anchored('bad\\name'), anchored('bad\nname'),
                b'/proc/self/fd/2147483648/a', b'/proc/self/fd/x/a', anchored('a' * 256),
                anchored('坏' * 100), anchored('bad') + b'\xff',
            ]
            for invalid in invalid_paths:
                check(rename(invalid, anchored('safe')) == -errno.EINVAL, 'invalid source rejected')
                check(rename(anchored('source.txt'), invalid) == -errno.EINVAL, 'invalid destination rejected')
            for iteration in range(20):
                destination = f'contested-{iteration}'
                names = [f'race-{iteration}-{n}' for n in range(12)]
                for name in names:
                    (directory / name).write_text(name, encoding='utf-8')
                barrier = threading.Barrier(len(names))
                results = [None] * len(names)
                errors = []

                def compete(index):
                    try:
                        barrier.wait(timeout=10)
                        results[index] = rename(anchored(names[index]), anchored(destination))
                    except BaseException as error:
                        errors.append(error)

                workers = [threading.Thread(target=compete, args=(index,)) for index in range(len(names))]
                for worker in workers:
                    worker.start()
                for worker in workers:
                    worker.join(timeout=15)
                check(not errors and not any(worker.is_alive() for worker in workers)
                      and results.count(0) == 1 and all(value in (0, -errno.EEXIST) for value in results),
                      f'exactly one race winner: {results}, {errors}')
                winner = results.index(0)
                check((directory / destination).read_text(encoding='utf-8') == names[winner]
                      and all((directory / name).exists() == (index != winner) for index, name in enumerate(names)),
                      'losing sources and winning target intact')
        finally:
            os.close(descriptor)
    print(f'Native files: {checks} checks passed, including close-on-exec process checks and 20 simultaneous 12-writer destination races')


if __name__ == '__main__':
    main()
