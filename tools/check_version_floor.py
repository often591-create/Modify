"""Reject stale or reused Android versions before building/publishing an APK."""
import argparse
import re
import subprocess
import sys


class VersionError(Exception):
    pass


def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()


def name_tuple(name):
    if not re.fullmatch(r'(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){1,2}', name):
        raise VersionError('Invalid numeric versionName: ' + name)
    parts = tuple(map(int, name.split('.')))
    return parts + (0,) * (3 - len(parts))


def parse_version(source):
    codes = re.findall(r'^\s*versionCode\s+([0-9]+)\s*$', source, re.M)
    names = re.findall(r'^\s*versionName\s+[\'\"]([^\'\"]+)[\'\"]\s*$', source, re.M)
    if len(codes) != 1 or len(names) != 1:
        raise VersionError('Expected one literal versionCode and versionName')
    code = int(codes[0])
    if not 1 <= code <= 2100000000:
        raise VersionError('versionCode outside Android range')
    return code, name_tuple(names[0]), names[0]


def version_at(ref):
    try:
        return parse_version(git('show', ref + ':app/build.gradle'))
    except (subprocess.CalledProcessError, VersionError) as exc:
        raise VersionError('Cannot establish version at ' + ref) from exc


def validate(branch_ref):
    head = git('rev-parse', 'HEAD')
    current = version_at(head)
    if branch_ref.startswith('refs/heads/'):
        remote = 'refs/remotes/origin/' + branch_ref[len('refs/heads/'):]
    elif branch_ref.startswith('refs/tags/'):
        remote = branch_ref
    else:
        raise VersionError('Expected a branch or tag ref')
    if git('rev-parse', '--verify', remote + '^{commit}') != head:
        raise VersionError('Checkout is no longer the remote head: ' + branch_ref)

    refs = git('for-each-ref', '--format=%(refname)', 'refs/remotes/origin', 'refs/tags').splitlines()
    parents = git('rev-list', '--parents', '-n', '1', head).split()[1:]
    checked = set()
    conflicts = []
    for ref in refs + parents:
        if ref == 'refs/remotes/origin/HEAD':
            continue
        tag = ref[len('refs/tags/'):] if ref.startswith('refs/tags/') else None
        if tag is not None and not re.fullmatch(r'v[0-9]+(?:\.[0-9]+){1,2}', tag):
            continue
        sha = git('rev-parse', '--verify', ref + '^{commit}')
        if sha == head:
            if tag is not None and name_tuple(tag[1:]) != current[1]:
                conflicts.append(ref + ' disagrees with checkout versionName')
            continue
        if sha in checked:
            continue
        checked.add(sha)
        other = version_at(sha)
        if current[0] <= other[0] or current[1] <= other[1]:
            conflicts.append(f'{ref}: {other[2]} / {other[0]} ({sha[:12]})')
    if conflicts:
        raise VersionError('Both versionCode and versionName must increase above every distinct '
                           'visible branch, version tag and direct parent:\n' + '\n'.join(conflicts))
    print(f'Version floor passed: {current[2]} / {current[0]}, {len(checked)} distinct comparison commits')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ref', required=True, help='Full GitHub branch or tag ref')
    args = parser.parse_args()
    try:
        validate(args.ref)
    except (VersionError, subprocess.CalledProcessError) as exc:
        print(str(exc), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
