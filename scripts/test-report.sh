#!/usr/bin/env bash
# Сводка последнего прогона тестов по модулям
cd "$(dirname "$0")/.." && python3 - <<'PY'
import glob, xml.etree.ElementTree as E
total = 0
for f in sorted(glob.glob('*/build/test-results/test/*.xml')):
    r = E.parse(f).getroot(); a = r.attrib; total += int(a['tests'])
    bad = int(a['failures']) + int(a['errors'])
    print(f"{'FAIL' if bad else 'ok  '} {f.split('/')[0]:28} {a['name'].split('.')[-1]:28} {a['tests']:>3} тестов, {bad} упало, {a['skipped']} пропущено, {float(a['time']):.1f} с")
    for c in r.iter('testcase'):
        for x in list(c.iter('failure')) + list(c.iter('error')): print('     ', c.get('name'), '—', (x.get('message') or '')[:300])
print('Всего:', total)
PY
