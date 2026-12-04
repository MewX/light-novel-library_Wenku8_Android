# Wenku8 Android 官网与发布分发（`gh-pages`）

本分支（`gh-pages`）托管轻小说文库 Android 官网与静态更新元数据，通过 **Cloudflare Workers Static Assets** 同时服务于：

- 主域名：`https://wenku8.app`
- 备用镜像域名：`https://wenku8.mewx.org`

核心静态端点：

| 路径 | 用途 | 缓存策略（`public/_headers`） |
| :--- | :--- | :--- |
| `/update.json` | v2.2.3+ 直装版（`default`）结构化更新清单（版本、APK 链接、SHA-256、大小、更新说明） | `public, max-age=0, must-revalidate` |
| `/version` | 兼容 v1.x 及 v2.0–v2.2.2 旧版的纯整数 `versionCode` | `public, max-age=0, must-revalidate` |
| `/releases/*.apk` | 构建期从 GitHub Releases 拉取并校验后发布的直装 APK（**不提交进 Git**，$0 / 0 R2 配额） | `public, max-age=31536000, immutable` |
| `/args/notice_sc`, `/args/notice_tc` | 客户端启动公告（简体 / 繁体） | 默认静态资源 |

---

## 每次版本更新完整操作清单（Release Checklist）

> **关键顺序**：**必须先在 GitHub Releases 上传并发布新 APK，再更新并推送本仓库 `gh-pages`。**
> 原因：Cloudflare Workers Builds 执行 `npm run build` 时会自动拉取并校验 `release-manifest.config.json` 中指向的 GitHub Release APK；若 APK 尚未上传或校验失败，构建会主动中断，避免出现“版本号已更新但安装包 404”的不同步状态。

### 第 1 步：在 Android 主仓库准备并构建发布包

在 `light-novel-library_Wenku8_Android`（`master` 分支）：

1. **升级版本号**：更新 `LightNovelLibrary/app-v2/build.gradle` 中的 `versionCode`（严格递增）与 `versionName`（例如 `113` / `"2.2.3"`）。
2. **运行双渠道更新与合规验证**（确保 `playstore` 渠道绝不包含 `REQUEST_INSTALL_PACKAGES` 或直装组件）：
   ```powershell
   cd LightNovelLibrary
   .\gradlew.bat :app-v2:testDefaultDebugUnitTest --tests "org.mewx.wenku8.data.update.*" --tests "org.mewx.wenku8.ui.update.*"
   .\gradlew.bat :app-v2:testPlaystoreDebugUnitTest --tests "org.mewx.wenku8.data.update.*" --tests "org.mewx.wenku8.ui.update.*"
   .\gradlew.bat :app-v2:processDefaultReleaseMainManifest :app-v2:processPlaystoreReleaseMainManifest
   ```
   > `PlayStoreUpdatePolicyIsolationTest` 与合并后的 `app-v2/build/intermediates/merged_manifests/playstoreRelease/processPlaystoreReleaseMainManifest/AndroidManifest.xml` 均须保证零 `REQUEST_INSTALL_PACKAGES` 残留。
3. **打签名正式包**（本地正式构建会自动上传 Crashlytics R8 mapping 与 NDK 符号）：
   - 在 Android Studio 中执行 **Build → Generate Signed App Bundle or APK...**（`app-v2/build.gradle` 不在仓库中保存签名密钥，**切勿**直接上传纯命令行 `assembleDefaultRelease` 产出的未签名包，否则客户端签名校验与覆盖安装都会失败）：
     - 直装版 APK（选择 `defaultRelease`）：
       `LightNovelLibrary/app-v2/default/release/app-v2-default-release.v<versionName>.<versionCode>.apk`
     - Google Play AAB（选择 `playstoreRelease`）：
       `LightNovelLibrary/app-v2/playstore/release/app-v2-playstore-release.aab`
4. **检查 APK 体积**：确认直装版 APK `<= 25 MiB`（Cloudflare Workers Static Assets 单文件上限；若未来超过 25 MiB，见文末“超过 25 MiB 时切换 R2”说明）。

---

### 第 2 步：上传二进制到 GitHub Releases 与 Google Play

1. **GitHub Releases（直装版必须先完成）**：
   - 在 `MewX/light-novel-library_Wenku8_Android` 新建 Release（Tag 例如 `v2.2.3`）。
   - 上传签名后的直装 APK，**以下两种文件名均自动兼容**（可直接上传 Android Studio 原生输出，无需手工改名）：
     - `app-v2-default-release.v<versionName>.<versionCode>.apk`（例如 `app-v2-default-release.v2.2.3.113.apk`，推荐 / 优先匹配）
     - `app-default-release.v<versionName>.<versionCode>.apk`（例如 `app-default-release.v2.2.3.113.apk`）
   - **部署后统一文件名**：无论 GitHub Release 上传的是上述哪一种文件名，脚本与工作流都会将其统一规范化部署为：
     `https://wenku8.app/releases/app-default-release.v<versionName>.<versionCode>.apk`（同时自动更新官网首页的直装 APK 直链下载按钮，无需再跳转 GitHub Releases）。
   - Release 正文支持两种写法（会自动填入 `update.json` 更新说明）：
     - 直接写中文更新列表（自动写入 `releaseNotesSc`，繁体客户端自动回退展示）；
     - 或使用 `## 简体中文` 与 `## 繁體中文` 两个二级标题分别填写（自动拆分写入 `releaseNotesSc` 与 `releaseNotesTc`）。
   - 点击 **Publish release**（确保不是 Draft 或 Pre-release，以便自动工作流与 Cloudflare 构建机可直接匿名 HTTPS 下载）。
2. **Google Play Console（Play 版）**：
   - 上传 `app-v2-playstore-release.aab` 并提交审核 / 发布。
   - Play 版走 Google Play Flexible In-App Updates，不依赖本仓库的 `/update.json` 与 `/releases/*.apk`。

---

### 第 3 步：更新 `gh-pages` 发布清单（推荐：自动 PR；也支持本地手工）

#### 方式 A（推荐）：GitHub Actions 自动提 PR，一键 Review 合并

> **首次使用前的一次性仓库设置**：在 GitHub 仓库进入 **Settings → Actions → General → Workflow permissions**，勾选 **Allow GitHub Actions to create and approve pull requests** 并保存。

在主仓库发布包含上述直装 APK 的 GitHub Release 后，工作流 `.github/workflows/sync-gh-pages-release-pr.yml`（**Sync Release to gh-pages PR**）会自动完成以下全部工作：

1. 自动匹配 `app-v2-default-release.v<versionName>.<versionCode>.apk` 或 `app-default-release.v<versionName>.<versionCode>.apk`（自动忽略 `playstore` / `debug` / `.aab`、Draft、Pre-release 以及修改旧版本 Release 带来的历史 `versionCode` 回退）。
2. 通过公开 HTTPS 下载 APK（验证 Cloudflare 可匿名拉取），校验体积 `<= 25 MiB`，并调用 Android SDK `apksigner verify`（确保已正式签名）与 `aapt2 dump badging`（确保包名为 `org.mewx.wenku8` 且二进制内部 `versionCode`/`versionName` 与文件名完全一致）。
3. 自动运行 `scripts/update-release-manifest.mjs` 同步更新 `release-manifest.config.json`（旧版本自动移入 `retainedReleases`，保留最近 2 个）与 `public/version`。
4. 在 CI 中执行完整 `npm ci && npm run build`（与 Cloudflare Workers Builds 完全一致，验证 Vite 构建、新旧 APK 全部 SHA-256 及 `dist/update.json` 产物）。
5. 推送分支 `release/gh-pages-v<versionName>-<versionCode>` 并向 `gh-pages` 创建（或更新）Pull Request。

**你只需要做**：
1. 打开自动生成的 PR，核对摘要里的版本、签名指纹、`dist/update.json` 预览与更新说明（如需精简文案、补充 `releaseNotesTc`，或同步更新 `public/args/notice_sc` / `public/args/notice_tc`，可直接在 PR 分支修改提交）。
2. 点击 **Merge pull request**，Cloudflare Workers Builds 会自动执行 `npm run build` 并**一次性原子切换上线**。
3. 如忘记随 Release 一起上传 APK，补传后点击 **Update release** 即可自动重新触发；也可随时在 **Actions → Sync Release to gh-pages PR → Run workflow** 手动指定 `release_tag` 触发。

---

#### 方式 B（备用）：本地手工更新 `gh-pages`（本仓库 `wenku8-pages`）

1. **同步远端 `gh-pages`**（防止和其他机器的提交冲突）：
   ```bash
   git fetch origin
   git pull --rebase origin gh-pages
   ```
2. **运行原子更新脚本**：
   脚本会自动计算本地 APK 的精确 `sizeBytes` 与 `sha256`、校验 `<= 25 MiB`、自动从 `app-v2-default-release.v<name>.<code>.apk` 或 `app-default-release.v<name>.<code>.apk` 推断 `versionCode` / `versionName` / `fileName`、将上一版移入 `retainedReleases`（默认保留最近 **2** 个历史版本），并**同时更新 `release-manifest.config.json` 与 `public/version`**。

   **Windows PowerShell：**
   ```powershell
   npm run update-release -- `
     --apk "..\light-novel-library_Wenku8_Android\LightNovelLibrary\app-v2\default\release\app-v2-default-release.v2.2.3.113.apk" `
     --github-url "https://github.com/MewX/light-novel-library_Wenku8_Android/releases/download/v2.2.3/app-v2-default-release.v2.2.3.113.apk" `
     --notes-sc "1. 直装版支持应用内后台下载与一键安装`n2. 优化版本检查与下载网络链路" `
     --notes-tc "1. 直裝版支援應用程式內背景下載與一鍵安裝`n2. 最佳化版本檢查與下載網路連線"
   ```

   **Bash / macOS / Linux：**
   ```bash
   npm run update-release -- \
     --apk "../light-novel-library_Wenku8_Android/LightNovelLibrary/app-v2/default/release/app-v2-default-release.v2.2.3.113.apk" \
     --github-url "https://github.com/MewX/light-novel-library_Wenku8_Android/releases/download/v2.2.3/app-v2-default-release.v2.2.3.113.apk" \
     --notes-sc "简体更新说明（可选）" \
     --notes-tc "繁體更新說明（可選）"
   ```

   > 如使用 `app-default-release.v2.2.3.113.apk` 作为 GitHub Release 文件名，直接替换 `--github-url` 即可；如需显式指定或覆盖，仍支持 `--version-code`、`--version-name`、`--file-name`、`--notes-sc-file`、`--notes-tc-file`。如不需要更新说明，可省略 `--notes-sc` 和 `--notes-tc`。

3. **（可选）按需更新站内其他内容**：
   - **客户端公告**：如需发公告，同步更新 `public/args/notice_sc` 与 `public/args/notice_tc`（保持简繁一致，链接仅使用 `https://`）。
   - **官网开发日志 / 特性文案**：仅大版本需要更新 `src/data/siteData.js` 或 `src/App.jsx`。

4. **本地预演构建与校验**（强烈建议推送前跑一次）：
   ```bash
   # 若已安装 node_modules，跑完整构建：
   npm run build

   # 若本机未装 vite 依赖，可直接单独验证 APK 拉取、哈希校验和 dist/update.json 生成：
   node scripts/fetch-release-apk.mjs
   ```
   确认终端输出：
   - `Verified & staged <fileName>`（及 `retainedReleases` 中的旧版本均校验通过）
   - `Emitted dist/update.json`
   - 执行 `git status`，确认**没有任何 `.apk`、`dist/` 或 `.apk-cache/` 被加入 Git 跟踪**。

5. **提交并推送触发 Cloudflare 自动原子部署**：
   ```bash
   git add release-manifest.config.json public/version
   # 如同时改了公告或官网代码，一并 git add
   git commit -m "chore(release): publish v2.2.3 (build 113)"
   git push origin gh-pages
   ```
   Cloudflare Workers Builds 会运行 `npm run build` 并在所有静态资产（`dist/update.json`、`dist/version`、`dist/releases/*.apk`）上传完毕后**一次性原子切换上线**。

---

### 第 4 步：上线后核验 Cloudflare 线上端点

等待 Cloudflare Workers Builds 部署完成后，执行以下核验：

```bash
# 1. 核验主域名与备用域名 update.json 已生效且不缓存过期清单
curl -sI https://wenku8.app/update.json
curl -s  https://wenku8.app/update.json
curl -s  https://wenku8.mewx.org/update.json

# 2. 核验旧版兼容端点 /version 与 update.json.versionCode 一致
curl -s https://wenku8.app/version
curl -s https://wenku8.mewx.org/version

# 3. 核验新 APK 响应头（200 OK / 正确 Content-Length / Accept-Ranges: bytes / immutable 缓存 / 正确 MIME）
#    无论 GitHub 源包名是否带 -v2-，部署后的线上路径均统一为 app-default-release.v<versionName>.<versionCode>.apk
curl -sI https://wenku8.app/releases/app-default-release.v2.2.3.113.apk
curl -sI https://wenku8.mewx.org/releases/app-default-release.v2.2.3.113.apk
```

预期检查点：
- `/update.json` 与 `/version`：`HTTP 200`，`Cache-Control: public, max-age=0, must-revalidate`，两者 `versionCode` 一致。
- `/releases/*.apk`：`HTTP 200`，`Content-Type: application/vnd.android.package-archive`，`Content-Length` 与 `update.json` 中 `sizeBytes` 完全一致，`Accept-Ranges: bytes`。
- 如存在 `retainedReleases`，上一版 `.apk` 的 `HEAD` 仍返回 `200`。

---

### 第 5 步：（仅按需）`wenku8_relay` 配合事项

常规小版本更新**无需**改动 `wenku8_relay`。仅在以下情况才需操作：

- **需要淘汰极旧版本（下发 HTTP `426 Upgrade Required`）** 或 **轮换 `WK8-RNE-1` 加密方案**：
  - 修改 `wenku8_relay/schemes/registry.ts` 中的 `MIN_SUPPORTED_VERSION_CODE`、`MIN_SUPPORTED_VERSION_NAME` 或 `RNE_SCHEME_POLICIES`。
  - 在 `wenku8_relay` 执行 `npm test && npx wrangler deploy`。
- **注意**：只有确认新版本在 Google Play 与 `wenku8.app/update.json` 均已全量生效后，才可抬高 `MIN_SUPPORTED_VERSION_CODE`。

---

## 故障排查与扩展说明

### 1. Cloudflare 构建报错常见原因
- `Desync detected: public/version (...) != current.versionCode (...)`：手动改了其中一个文件，重新运行 `npm run update-release` 即可恢复一致。
- `Failed to download ... HTTP 404`：GitHub Release 尚未 Publish、仍为 Draft，或 `--github-url` 里的文件名拼写不一致。
- `Verification failed ... sha256_mismatch / size_mismatch`：GitHub Releases 上传的 APK 与本地传入 `--apk` 的不是同一份构建产物。
- `exceeds_25mib_limit`：APK 体积超过了 Cloudflare Workers Static Assets 25 MiB 单文件上限。

### 2. 未来若 APK 超过 25 MiB 如何无缝切换到 Cloudflare R2
Android 客户端已将 `dl.wenku8.app` 加入受信下载域名白名单（`TRUSTED_UPDATE_APK_HOSTS`），切换 R2 **不需要修改任何客户端代码**：

1. 创建 R2 存储桶（如 `wenku8-releases`）并绑定自定义域名 `dl.wenku8.app`（配置 Cache Rule 缓存 `/releases/*.apk` 以节省 Class B 读取配额）。
2. 上传新 APK 至 R2 并验证 `HEAD https://dl.wenku8.app/releases/<fileName>` 返回 `200`。
3. 将 `release-manifest.config.json` 的 `primaryOrigin` 改为 `https://dl.wenku8.app`（并让 `fetch-release-apk.mjs` 跳过本地打包 APK），客户端即自动改走 R2 + Cloudflare CDN。

---

## 本地前端开发命令

```bash
# 安装依赖
npm install

# 本地开发预览
npm run dev

# 离线前端调试构建（跳过拉取 APK，但仍校验 manifest 并生成 dist/update.json）
SKIP_APK_FETCH=1 npm run build   # Bash/macOS/Linux
$env:SKIP_APK_FETCH="1"; npm run build  # PowerShell

# 完整生产构建（Vite + 拉取并校验 GitHub Releases APK）
npm run build

# 代码规范检查
npm run lint
```
