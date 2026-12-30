#!/usr/bin/env bash
# Run on the shared Hetzner host, where live-apps-backup is already installed.
set -euo pipefail
umask 077
script=/usr/local/sbin/live-apps-backup
candidate=$(mktemp "${script}.village.XXXXXX")
trap 'rm -f "$candidate"' EXIT
python3 - "$script" "$candidate" <<'PY'
import pathlib
import sys

source, destination = map(pathlib.Path, sys.argv[1:])
text = source.read_text()
if 'dump_database village-preview-db-1 village' not in text:
    anchor = 'dump_database grabit-live-database-1 grabit\n'
    extension = '''
# The private Village preview is optional; the other backups continue if it is stopped.
village_backup=false
if [ "$(docker inspect -f '{{.State.Running}}' village-preview-db-1 2>/dev/null || true)" = true ]; then
    dump_database village-preview-db-1 village
    village_backup=true
fi
'''
    config_anchor = 'for item in "${configs[@]}"; do\n'
    config_extension = '''if "$village_backup"; then
    configs+=(opt/village-preview/.env opt/village-preview/compose.preview.yaml opt/village-preview/release-manifest.txt)
fi
'''
    if text.count(anchor) != 1 or text.count(config_anchor) != 1:
        raise SystemExit('Unexpected shared backup script; inspect before updating.')
    text = text.replace(anchor, anchor + extension).replace(config_anchor, config_extension + config_anchor)
if 'opt/village-preview/compose.public.yaml' not in text:
    anchor = '    configs+=(opt/village-preview/.env opt/village-preview/compose.preview.yaml opt/village-preview/release-manifest.txt)\n'
    if text.count(anchor) != 1:
        raise SystemExit('Unexpected Village backup configuration; inspect before updating.')
    text = text.replace(anchor, anchor + '    if [ -f /opt/village-preview/compose.public.yaml ]; then configs+=(opt/village-preview/compose.public.yaml); fi\n')
destination.write_text(text)
PY
bash -n "$candidate"
if ! cmp -s "$script" "$candidate"; then
    cp -a "$script" "${script}.before-village"
    install -m 755 "$candidate" "$script"
fi
