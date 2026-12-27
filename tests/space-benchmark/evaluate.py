"""Run the production model against a frozen partition and write one auditable decision per line."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from freeze import EXPECTED, HERE, OLDER_SUITE

GUARD_SHA = '1f042d86dcaa9dc2fc9b868569e7f731084223b359966ad6471c52a2f46ac5bf'

def main(valid_hashes=(*EXPECTED.values(), GUARD_SHA)):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--cases', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    digest = hashlib.sha256(args.cases.read_bytes()).hexdigest()
    if digest not in valid_hashes:
        raise ValueError(f'Unexpected partition hash {digest}')
    app = args.source.resolve() / 'app/src/main'
    core = args.source.resolve() / 'core/src/main/java'
    stubs = OLDER_SUITE / 'stubs'
    compiler = ([shutil.which('javac')] if shutil.which('javac') else
                ['java', '-XX:-UsePerfData', '-m', 'jdk.compiler/com.sun.tools.javac.Main'])
    with tempfile.TemporaryDirectory(prefix='weboard-space-') as temp:
        subprocess.run([*compiler, '-source', '17', '-target', '17', '-encoding', 'UTF-8', '-d', temp,
                        '-sourcepath', os.pathsep.join(map(str, [app/'java', core, stubs])),
                        HERE/'SpaceBenchmark.java', app/'java/org/weboard/ime/data/TypingModel.java'], check=True)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(['java', '-XX:-UsePerfData', '-Xmx450m', '-cp', temp,
                        'org.weboard.ime.data.SpaceBenchmark', app/'assets', args.cases, args.out], check=True)

if __name__ == '__main__':
    main()
