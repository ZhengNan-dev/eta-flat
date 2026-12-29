#!/usr/bin/env bash
# DSH 主链路验证（GitHub runner，无需 Android）：
#   1) 从 npm 安装真实 DSH 插件包（与 Maple 安装链路同源：registry tgz）
#   2) 用 Eta 仓库内置的 host.mjs 起 node 进程，走 Kotlin 端同样的 JSONL 协议 init 握手
#   3) 读取 tools 目录并调用其中一个工具，确认返回 text
# 任一步失败即非零退出。
set -euo pipefail

PLUGIN="${PLUGIN_NAME:-dsh-go}"
VERSION="${PLUGIN_VERSION:-}"
HOST_DIR="app/src/main/assets/plugin_host"
WORK="$(mktemp -d)"
PLUGIN_DIR="$WORK/plugin"
WS_DIR="$WORK/workspaces-plugin"   # host 要求：dirname(plugin)/workspaces-<plugin 目录名>
mkdir -p "$PLUGIN_DIR" "$WS_DIR"

echo "== node: $(node --version)"

# ---- 1) 安装插件包 ----
# PLUGIN_NAME=fixture 时不走 npm：生成一个最小 DSH 插件（注册一个工具），验证“注册→列表→调用”闭环；
# 否则 npm pack + 解包（等价于 PluginPackages.stage 的 tgz 解包），验证真实包的安装与加载。
if [ "$PLUGIN" = "fixture" ]; then
  cat > "$PLUGIN_DIR/package.json" <<'PKG'
{ "name": "dsh-ci-fixture", "version": "0.0.1", "type": "module", "main": "./index.js" }
PKG
  cat > "$PLUGIN_DIR/index.js" <<'JS'
// 与 Maple 宿主契约一致：default export 为 apply(ctx, config)，inject 声明依赖的宿主服务。
export const inject = ['tools'];
export default function apply(ctx) {
  ctx.tools.register('echo_ci', {
    description: 'Echo back the given text (CI fixture).',
    parameters: { type: 'object', properties: { text: { type: 'string' } }, required: ['text'] },
    async execute(args) { return { text: 'echo:' + (args?.text ?? '') }; },
  });
}
JS
  echo "== installed dsh-ci-fixture@0.0.1 (fixture)"
else
  cd "$WORK"
  if [ -n "$VERSION" ]; then npm pack "$PLUGIN@$VERSION" --silent; else npm pack "$PLUGIN" --silent; fi
  TGZ="$(ls *.tgz | head -1)"
  tar -xzf "$TGZ" -C "$PLUGIN_DIR" --strip-components=1
  test -f "$PLUGIN_DIR/package.json" || { echo "FAIL: no package.json after unpack"; exit 1; }
  echo "== installed $(node -p "require('$PLUGIN_DIR/package.json').name")@$(node -p "require('$PLUGIN_DIR/package.json').version")"
fi
# Maple 在手机上按 plugin_dependencies.json 预打包依赖树；CI 用 npm 装出等价的 node_modules（仅验证宿主协议链路）
cd "$PLUGIN_DIR"
if node -e "const p=require('./package.json');process.exit(Object.keys({...p.dependencies,...p.peerDependencies}).length?0:1)"; then
  npm install --omit=dev --ignore-scripts --no-audit --no-fund --silent
  echo "== deps installed: $(ls node_modules 2>/dev/null | wc -l) packages"
fi

# ---- 2) 起宿主并发 init（与 Kotlin PluginProcess 相同的参数形态）----
cat > "$WORK/probe.mjs" <<'EOF'
import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { dirname, resolve } from 'node:path';

const [host, dir, ws] = process.argv.slice(2);
// 与 Maple PluginProcessLaunch 相同的探测：Node 支持 --allow-net 才加（22 不支持，24+ 支持）
const { execSync } = await import('node:child_process');
let extra = [];
try { execSync('node --allow-net --version', { stdio: 'ignore' }); extra = ['--allow-net']; } catch {}
// 与 Maple hostCommand 完全一致的权限白名单：host/插件目录/临时目录/workspaces 可读，后三者可写
const tmp = await (await import('node:fs/promises')).mkdtemp('/tmp/dsh-probe-');
// Node 权限模型按 realpath 比对；runner 的 checkout 目录可能经符号链接，必须用 realpath
const { realpath: rp } = await import('node:fs/promises');
const ENTRY = await rp(resolve(host)), H = dirname(ENTRY), D = await rp(resolve(dir)), W = await rp(resolve(ws)), T = await rp(tmp);
const perm = [
  `--allow-fs-read=${H}`, `--allow-fs-read=${D}`, `--allow-fs-read=${T}`, `--allow-fs-read=${W}`,
  `--allow-fs-write=${D}`, `--allow-fs-write=${T}`, `--allow-fs-write=${W}`,
];
const child = spawn('node', ['--permission', ...extra, ...perm, ENTRY, D, W], {
  stdio: ['pipe', 'pipe', 'inherit'], env: { ...process.env, NODE_NO_WARNINGS: '1' },
});
const pending = new Map();
let seq = 0;
createInterface({ input: child.stdout }).on('line', line => {
  let msg; try { msg = JSON.parse(line); } catch { return; }
  if (pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); }
});
function request(op, params) {
  const id = ++seq;
  return new Promise((ok, fail) => {
    const t = setTimeout(() => fail(new Error(`timeout: ${op}`)), 60000);
    pending.set(id, m => { clearTimeout(t); ok(m); });
    child.stdin.write(JSON.stringify({ id, op, params }) + '\n');
  });
}
const die = m => { console.error('FAIL:', JSON.stringify(m)); child.kill(); process.exit(1); };
let closing = false;
child.on('exit', (code, sig) => { if (!closing) { console.error(`FAIL: host exited unexpectedly code=${code} sig=${sig}`); process.exit(1); } });

const init = await request('init', { config: {}, locale: 'zh-CN', app: '2.3.3' });
if (init.error) die(init);
const tools = init.result?.tools ?? [];
console.log(`== init ok, tools: ${tools.length}`);
// 真实包可能只贡献 prompts/hooks 而不提供工具（如 dsh-context）；此时仅要求 init 成功。
if (!tools.length) {
  if (process.env.REQUIRE_TOOLS === '1') die({ msg: 'no tools registered', result: init.result });
  console.log('== init ok (no tools contributed by this package)');
  closing = true; child.stdin.end(); process.exit(0);
}
for (const t of tools) console.log('   -', t.name ?? t.function?.name);

// ---- 3) 调用一个工具：优先选无必填参数的 ----
const pick = tools.find(t => {
  const p = t.parameters ?? t.function?.parameters ?? {};
  return !(p.required ?? []).length;
}) ?? tools[0];
const name = pick.name ?? pick.function?.name;
const schema = pick.parameters ?? pick.function?.parameters ?? {};
// 必填参数一律给占位值，避免因缺参而误判为宿主故障
const args = Object.fromEntries((schema.required ?? []).map(k => [k, 'ci']));
const call = await request('tool', { name, arguments: args, callId: 'c1', sessionId: 'probe' });
if (call.error) die(call);
const text = call.result?.text;
if (typeof text !== 'string') die({ msg: 'tool returned no text', result: call.result });
console.log(`== tool "${name}" -> isError=${call.result.isError === true}, text: ${JSON.stringify(text.slice(0, 200))}`);
if (call.result.isError === true) die({ msg: 'tool reported isError', result: call.result });
closing = true; child.stdin.end();
EOF

node "$WORK/probe.mjs" "$GITHUB_WORKSPACE/$HOST_DIR/host.mjs" "$PLUGIN_DIR" "$WS_DIR"
echo "== DSH main chain OK"
