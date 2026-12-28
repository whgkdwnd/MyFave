// SQL 측정: 예열 1회 + 5회 중앙값. 60초를 넘으면 ">60s"로 한 번만 기록한다.
//   node measure-sql.mjs --n 100000 --label baseline [--only list_first,list_deep]
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { queries } from './queries.mjs';

const args = Object.fromEntries(process.argv.slice(2).join(' ').split('--').filter(Boolean).map((s) => s.trim().split(/\s+/)));
const n = Number(args.n);
if (![1e5, 1e6, 1e7].includes(n) || !args.label) throw new Error('--n 100000|1000000|10000000 --label <이름> 필요');
const REPEAT = 5;
const LIMIT_MS = 60_000;
const outDir = join(dirname(fileURLToPath(import.meta.url)), '../docs/results/large-data');
mkdirSync(join(outDir, 'plans'), { recursive: true });

const psql = (sql) => execFileSync('docker', ['exec', '-i', 'myfave-large-postgres', 'psql', '-U', 'postgres', '-d', 'myfave_large',
  '-v', 'ON_ERROR_STOP=1', '-qAt'], { input: `set statement_timeout=${LIMIT_MS};\n${sql};\n`, encoding: 'utf8', stdio: 'pipe', maxBuffer: 1 << 28 });

const actual = Number(psql('select count(*) from products'));
if (actual !== n) throw new Error(`적재 규모 불일치: --n ${n}, 실제 상품 ${actual}`);

function explain(sql) {
  try {
    return JSON.parse(psql(`explain (analyze, buffers, format json) ${sql}`))[0];
  } catch (e) {
    if (String(e.stderr).includes('statement timeout')) return null;
    throw e;
  }
}
const median = (xs) => [...xs].sort((a, b) => a - b)[Math.floor(xs.length / 2)];
// 어떤 방식으로 테이블을 읽었는지 — 결과를 읽어 온 말단 노드
function scanOf(node) {
  if (!node.Plans?.length) return `${node['Node Type']}${node['Index Name'] ? `(${node['Index Name']})` : ''}`;
  return node.Plans.map(scanOf).join('+');
}

// 커서 측정 기준점: list_deep의 OFFSET 바로 앞 상품
const [createdAt, productId] = psql(`select created_at, product_id from products where deleted_at is null
  order by created_at desc, product_id desc offset ${n / 2 - 1} limit 1`).trim().split('|');
const all = queries(n, { createdAt, productId });
const names = args.only ? args.only.split(',') : Object.keys(all);
const rows = ['query,median_ms,min_ms,max_ms,hit_blocks,read_blocks,scan'];
const plans = {};
for (const name of names) {
  if (!all[name]) throw new Error(`없는 쿼리: ${name}`);
  let line;
  if (!explain(all[name])) {
    line = [name, '>60s', '', '', '', '', ''];
  } else {
    const runs = Array.from({ length: REPEAT }, () => explain(all[name])).filter(Boolean);
    if (runs.length < REPEAT) throw new Error(`${name}: 반복 중 시간 초과 — 60초 경계라 재측정 필요`);
    const ms = runs.map((r) => r['Execution Time']);
    const mid = runs[ms.indexOf(median(ms))];
    plans[name] = mid;
    line = [name, median(ms).toFixed(2), Math.min(...ms).toFixed(2), Math.max(...ms).toFixed(2),
      mid.Plan['Shared Hit Blocks'], mid.Plan['Shared Read Blocks'], scanOf(mid.Plan)];
  }
  rows.push(line.join(','));
  console.log(line.join('\t'));
}
writeFileSync(join(outDir, `${args.label}-${n}.csv`), rows.join('\n') + '\n');
writeFileSync(join(outDir, 'plans', `${args.label}-${n}.json`), JSON.stringify(plans, null, 1));
