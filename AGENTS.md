# 项目代理入口

从业务项目的工作区运行以下 Bash 命令（Windows 可用 Git Bash）。优先使用同级规则库；缺少时在系统临时目录克隆并复用。

```bash
(
  set -eu
  project_root=$(git rev-parse --show-toplevel)
  rules="$(dirname "$project_root")/Agents-Rules"
  url=https://github.com/RELAY-CN/Agents-Rules.git
  is_rules_repo() {
    [ -e "$1/.git" ] || return 1
    origin=$(git -C "$1" config --get remote.origin.url) || return 1
    case "${origin%.git}" in
      https://github.com/RELAY-CN/Agents-Rules|git@github.com:RELAY-CN/Agents-Rules|\
      ssh://git@github.com/RELAY-CN/Agents-Rules) return 0 ;;
      *) return 1 ;;
    esac
  }
  if ! is_rules_repo "$rules"; then
    rules="${TMPDIR:-${TEMP:-${TMP:-/tmp}}}/Agents-Rules"
    if [ ! -e "$rules" ]; then
      git clone -- "$url" "$rules"
    fi
    is_rules_repo "$rules" || { echo "规则缓存路径已被占用：$rules" >&2; exit 1; }
  fi

  cd -- "$rules"
  test -r AGENTS.md
  git rev-parse --show-toplevel
)
```

读取输出目录中的 `AGENTS.md`，按其更新约定和索引加载规则。识别项目时使用原业务项目的根目录和 Git origin。
