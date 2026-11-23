---
name: upstream-sync
description: 将上游 ClouGence/open-cdm 的最新变更（upstream/main）同步到 siliconflow fork 并发起 sync PR。当用户提到同步上游、sync upstream、合并 upstream/main、准备或评审上游同步 PR 时使用。
---

# 上游同步流程

将上游（https://github.com/ClouGence/open-cdm）最新变更合并进内部 fork（https://github.com/siliconflow/open-cdm）。

## 步骤 0：前置检查

```bash
# 工作区必须干净（本仓库常有未提交改动，有则先处理）
git status --porcelain

# 本地 main 与远端一致
git checkout main && git pull origin main
```

工作区不为空或 pull 失败（发散/冲突）时中止，先处理再继续。

另做一次性防护配置（只需设置一次）：

```bash
# upstream 禁止推送，防止误推内部代码到公开上游
git remote set-url --push upstream no-push
```

## 步骤 1：确定同步基点与目标版本

```bash
git fetch upstream

# 当前基点：上次同步到的位置
BASE=$(git merge-base main upstream/main)
git describe --tags "$BASE"                     # 如 v4.7.0

# 待同步清单（上游 commit 均带 PR 号）
git log --oneline --no-merges "$BASE..upstream/main"

# 目标版本号（跟随 upstream/main，不依赖 tag 是否发布）
git show upstream/main:backend/gradle.properties | grep cg.clouddm.main.version
```

产出三样东西，供后续步骤使用：

1. **基点**：`$BASE` 的 SHA + tag（写入 PR 描述，锁定“从哪里开始”；SHA 记下来，步骤 6 直接复用，不重新计算）；
2. **待同步 PR 清单**：`$BASE..upstream/main`，直接作为 PR 描述的上游变更部分；
3. **目标版本**：从 gradle.properties 读出，统一用于分支名、merge message、PR 标题。

## 步骤 2：建同步分支

```bash
git checkout -b sync/upstream-v<目标版本>    # 例：sync/upstream-v4.8.0
```

建分支前先 `git branch --list 'sync/*'` 确认没有同名残留分支。

## 步骤 3：拉取并合并上游

```bash
git merge upstream/main -m "Merge upstream/main (v<目标版本>) into siliconflow fork"
```

## 步骤 4：解决冲突

**兜底总则**：以下清单只是已知冲突类型，不是完整预案。未列出的冲突一律：先保持内部结构，读懂上游 diff 意图后等价移植；拿不准的暂停并人工确认，禁止盲目 `-ours`/`-theirs`。

已知类型的处理原则：

1. **`.github/workflows/*`（modify/delete）**：内部已删除 GitHub workflows 改用 Jenkins → 保持内部删除。
2. **`frontend/src/locales/en.json` / `zh.json`**：双方在 JSON 尾部各自追加 key → 全部保留（内部 dmops 文案 + 上游新文案），然后运行：
    ```bash
    cd frontend && npm run check-i18n    # 校验 key 完整性与 en/zh parity
    ```
    check-i18n 失败必须修复，不得跳过。
3. **`AppContentHeader.vue` 等前端组件**：保持内部结构，把上游新增逻辑（如 dark mode 规则）等价迁移到内部对应位置（如 `app-shell.less`）。
4. **`package-lock.json`**：以合并后的 `package.json` 为准重新生成（`npm install`），不手工挑 lock 内容。
5. **Flyway migration 目录**（重点，见步骤 6）：merge 会静默成功，必须显式检查。

## 步骤 5：验证与功能确认

merge 和冲突处理完成后，开 PR 前先做：

1. **人工构建验证**（按仓库规则）：
    - 前端有改动：`cd package && ./all_build.sh web`，必须退出码 0；
    - 后端有改动：`cd backend && ./gradlew -Pprofile=dev -Ptarget=none -PbuildFrontend=true buildx local -x test`；
    - 涉及 auth / 权限 / DAO / 数据源插件时，扩大到相关模块测试。

2. **涉及功能清单 + 人工功能验证**：根据步骤 1 的 PR 清单，梳理本次同步涉及的功能面（如：数据源新增、auth 重构等），逐项列出并人工验证：
    - 重点覆盖与内部改动相交的区域；
    - 用户可见行为变更按 `frontend/AGENTS.md` 要求用 @Browser 复测。

## 步骤 6：Flyway migration 专项检查

上游每次可能新增 migration，而 git 无法发现版本号撞车（合并静默成功，Flyway 启动才报错）：

```bash
# 用步骤 1 记录的基点 SHA（此时代码已 merge，不能重新计算 merge-base）
# 上游新增的 migration
git diff --name-only --diff-filter=A <BASE_SHA> upstream/main -- \
  backend/clouddm-boot/boot-initialization/src/main/java/com/clougence/clouddm/init/component/scripts/
# 与内部已有文件比对版本号（V<yyyyMMddNNN> 前缀），不得同号
```

同时确认：

- 上游没有**修改**历史 migration（`--diff-filter=M` 应为空）；
- 若撞号，改上游新文件的序号为其日期序列的下一个可用号，并在 PR 说明中记录。

## 步骤 7：推送并开 PR

```bash
git push origin sync/upstream-v<目标版本>
gh pr create --repo siliconflow/open-cdm \
  --base main --head sync/upstream-v<目标版本> \
  --title "sync: merge upstream/main (v<目标版本>)" \
  --body-file <PR描述文件>
```

PR 描述固定四部分：

1. **同步范围**：merge-base SHA + 基点版本（如 `e68697d0a (v4.7.0)`）；
2. **上游变更清单**：由 `$BASE..upstream/main` 生成的 PR 列表；
3. **冲突解决说明**：逐条列出冲突文件及处理方式（含 Flyway 改号、组件迁移）；
4. **验证与其他**：构建验证结果、功能验证清单、依赖变化、migration 检查结论。

## 步骤 8：合并（关键约束）

> **sync PR 必须用 merge commit 合并，禁止 squash / rebase。**
> squash 会消除与 upstream 的共同历史，导致下次 merge-base 失效、冲突全量重演。

```bash
gh pr merge <N> --repo siliconflow/open-cdm --merge
```

## 合并后

```bash
git checkout main && git pull origin main
```

同步用的旧分支暂不删除；下次建分支前靠步骤 2 的查重避免命名冲突。
