# EasyOA Distribution / Release 验收记录

历史官方 RC 结论（2026-10-11）：**READY FOR RC TESTING**。官方 `v0.2.0-rc.1` 已自动签名发布并通过 GitHub 重新下载、安装、业务、备份恢复与重启验收。Stable `v0.2.0` 已于 2026-12-01 签名发布，远端与本地资产复核见文末；下文按批次保留历史证据。

2026-10-19 的本地可靠性与安全修复见文末独立记录；不会替换下文历史验收结论。

验收日期：2026-10-08 至 2026-10-09。工作区版本：`0.2.0`。
本记录对应本次发行基础设施实现。业务 Phase 8 / Phase 9 已交付的范围保持不变。
以下为该次历史记录；2026-10-10 至 2026-10-11 的 RC 验收结果在文末追加。

## License / Version

- 新版本：Community Edition，`AGPL-3.0-only`，完整许可证在根 `LICENSE`。
- `NOTICE` 保留历史 MIT 版本说明及原 MIT 版权、许可文本；没有重写历史 Tag。
- 根 `VERSION`、后端 Maven、前端 package / lock 同为 `0.2.0`；Tag 必须是 `v0.2.0`。

## Created / Modified / Removed

- Created：`easyoactl`、`easyoactl.ps1`、`VERSION`、`NOTICE`、bootstrap / integrity / release 工具和回归测试、`release.yml`、公开 About API / 页面及截图、本文。
- Modified：CI、Compose / Dockerfile / Nginx、版本与构建元数据、README / 部署 / 开发文档、项目宪法、Git 忽略规则、登录 / 初始化 / 登录后源码入口。
- Removed：旧 `start.sh` / `start.ps1`，不再作为启动入口。源码没有生产签名绕过路径。
- 本地 Agent Skills 仍被 Git 忽略，未进入发行包；`AGENTS.md` / `EasyOAAgent.md` 可由 Git 跟踪。

## easyoactl Commands

`help`、`version`、`install`、`start`、`stop`、`restart`、`status`、`logs`、`doctor`、`verify`、`dev`、`backup`、`restore`、`upgrade`。

默认只显示帮助。Linux / macOS 使用 `./easyoactl`；Windows 使用 `easyoactl.ps1`。Windows 的 backup / restore / upgrade 明确拒绝执行，需使用 Linux / macOS。
生产部署使用验证通过的离线镜像；源码开发使用显式 `dev`，不伪装为官方发行。

## Official Release Verification

真实临时 Ed25519 密钥验收了清单签名、归档校验和签名，以及签名后文件哈希检查。
正式发行目录含 94 个受保护文件，最终生成六个资产：

```text
EasyOA-v0.2.0.tar.gz
EasyOA-v0.2.0.tar.gz.sha256
EasyOA-v0.2.0.tar.gz.sha256.sig
manifest.sha256
manifest.sig
release-public-key.pem
```

包内含 CLI、版本、许可证、部署说明、Compose、配置示例、签名元数据、实际 API jar、前端 dist、四个服务的离线镜像及运行脚本。扫描确认没有 `.env`、数据、附件、日志、备份、node_modules、target、Git、本地 Skills 或签名私钥。
压缩包由 Python 直接写入正式文件，避免 macOS 系统 tar 夹带 AppleDouble；签名前会验证归档结构可安全解压。

实际修改 LICENSE、API jar、清单、签名后，生产启动均在服务变化前拒绝。恢复原文件后校验成功。后端 About 的签名身份绑定编译公钥指纹、清单、VERSION 和实际运行 jar；失败时显示 Unofficial Build。
About 的身份判定覆盖 API 制品，整个部署文件集由 CLI 校验。这不能替代主机本身的安全。

验收密钥仅用于本地测试，不是 YEXIAONAN 官方发布密钥；验收结束后删除临时私钥。未配置 GitHub Secret，未把私钥写入 Git、日志、镜像构建参数或发行资产。

## GitHub Release Workflow

`.github/workflows/release.yml` 由 `push tag v*.*.*` 触发，版本 / 重复发布检查通过后复用完整 CI，然后构建 Docker、组装、签名、归档并调用 GitHub API 创建 Release、上传和核对六个资产。

采用暂存 Draft 完成上传，全部成功后才发布为非 Draft；稳定版本为普通 Release，预发布版本为 Pre-release，标题 `EasyOA vX.Y.Z`，自动生成 Release Notes。前置失败不创建 Release；上传失败只清理本次不完整 Draft；已存在的正式或 Draft Release 都拒绝覆盖。仅 publish job 的 `GITHUB_TOKEN` 具有 `contents: write`。

```text
Release Workflow Created: YES
Tag Trigger Verified: NO
GitHub Release Creation Verified: NO
Release Assets Upload Verified: NO
Signature Generation Verified: YES
Private Key Exposure: NO
```

Tag 模式、版本一致性、Workflow 语法和依赖门禁已在本地检查；GitHub 创建 / 上传协议的正常、预发布、重复和失败清理分支使用 API 测试替身验证。
真实 Tag 事件、GitHub Release 创建和资产上传：**NOT VERIFIED**。验收阶段遵循原任务禁止未经授权 push / tag / release / 设置 Secret 的约束，选择允许的本地核心逻辑验收。随后用户单独授权推送源码；普通分支 push 只触发 CI，不触发 Release。API 测试替身不算远端发布证据。

## Tests

| 验收项 | 本次结果 |
| --- | --- |
| 后端 JDK 21，完整 test + package，Testcontainers PostgreSQL | 17 份实际 Surefire 报告：113 tests，0 failures，0 errors，0 skipped；成功打包 |
| 前端 Node 22，npm ci、type-check、build | 全部通过；正式前端镜像构建通过 |
| Python CLI / release / archive 回归 | 主套件 28 项：25 通过、3 跳过；另行执行原先跳过的 2 项原生 PowerShell 测试和 1 项真实 Docker 代理测试，均通过 |
| 静态 / 配置检查 | Bash / PowerShell 解析、actionlint、Tag / 所有版本源一致、生产 / 开发 Compose、git diff --check 通过 |
| 完整发行核心 | 真实 Docker build / pull、jar 元数据一致性、94 文件清单、两种签名、归档 / SHA-256、六资产核对通过 |
| Quick installer | 使用最终真实六资产、公钥、签名和归档；验证后安全解压并调用 install 成功。下载传输及 Docker 服务调用为测试替身，GitHub 实际下载未验证 |
| 实际生产 Docker 部署 | 独立项目 / 端口：install、重复 start 保留配置、HTTPS API 健康 / 版本 / 签名身份、status / logs / doctor / restart / stop 通过 |
| 实际备份恢复 | PostgreSQL 标记行和附件经过备份、修改、restore --yes 后恢复；无确认拒绝恢复；恢复前安全备份成功 |
| 篡改拒绝启动 | LICENSE / jar / manifest / signature 篡改均真实验证拒绝；API 身份降为未验证 |
| 源码开发 | JDK 21 + Node 22 实际启动后端和 Vite；Development Build 可用；退出清理自有进程 |
| UI | 1024 / 1280 / 1440 About、错误 / 重试、首次初始化 / 登录入口、MEMBER 侧栏源码入口通过；已查看真实截图 |

主套件的跳过原因是默认运行环境未将临时 PowerShell 放入 PATH，且真实 Docker 代理测试需要显式启用；补测均完成。
原生 Windows 的真实生产服务启动：**NOT VERIFIED**。PowerShell 解析 / 密码保留 / 原生签名检查在 macOS PowerShell 7.4.13 完成，不能等同于 Windows Docker 实测。

后续 Windows CI 兼容修复：原提交的 Windows 脚本检查失败，本地以 Windows 常用 cp1252 默认编码复现了含中文 Workflow 的读取异常。测试文件、配置和子进程输出现在显式使用 UTF-8，版本同步保留 UTF-8 / LF，CI 设置 `PYTHONUTF8=1`。新增中文版本配置在非 UTF-8 默认编码下的回归用例；本地新套件 29 项，26 通过、3 跳过（当前环境无可用 PowerShell，真实代理测试需显式启用），模拟 cp1252 的 4 项版本 / Workflow 检查全部通过。真实 Windows 回归结果以本次修复提交的 GitHub CI 为准，未删除 Windows 门禁。

本地日志和测试产物位于 Git 忽略的 `.ai-local/distribution-validation/`，最终资产在 `release-validated/assets/`。测试容器、卷和进程已清理，用户原有开发数据库保持运行。

## Manual Configuration Required

1. 在仓库外生成并妥善保管官方 Ed25519 密钥，设置 Actions Secret `EASYOA_RELEASE_SIGNING_KEY`。
2. 将对应公钥提交到 `integrity/release-public-key.pem`，或设置 Repository Variable `EASYOA_RELEASE_PUBLIC_KEY`，并通过独立可信渠道公布 DER SHA-256 指纹。安装者不能仅信任同一下载源提供的公钥。
3. 发布前确认 Workflow 和本次实现已进入默认分支；获得 Tag 发布授权后推送与 VERSION 一致的 Tag。在 Actions / Releases 实际确认非 Draft Release 和全部六资产，再更新上面的三个远端验证状态。

缺少或不匹配签名配置时 Workflow 安全失败，不发布无签名包。

## Known Limitations

- 本次已实现真实发布 API 路径并完成本地完整发行核心；尚未实际创建 `v0.2.0` GitHub Release，当前不能把该版本下载链接当作已存在资产。
- 当前离线镜像归档为 linux/amd64，未实现多架构发行。
- upgrade 接收已取得的、更高稳定版本的签名目录；没有在线更新下载、自动降级或数据库自动回滚。旧未签名版本首次迁移需手动规划，不能直接使用签名目录升级路径。
- Windows backup / restore / upgrade 尚不支持；真实 Windows 生产启动待验收。
- 没有实现 Pro、License Key、激活、设备绑定或功能限制。

八项最终结论：新版本 AGPL-3.0-only **YES**；历史 MIT 说明 **YES**；取消旧 start 入口 **YES**；生产强制签名 **YES**；篡改拒绝启动实测 **YES**；源码开发可用实测 **YES**；私钥未进入 Git **YES**；未实现任何 Pro / 激活逻辑 **YES**。

## v0.2.0-rc.1 Release Candidate Validation（2026-10-10 至 2026-10-11）

本次冻结业务范围，只修复验收发现的问题并补充部署文档。主工作区四个版本源保持 `0.2.0`，README 保留待发布状态；隔离源码快照使用版本工具同步为 `0.2.0-rc.1`，真实构建、签名及部署该 RC。**签名使用一次性 Ed25519 测试密钥，验收包不是官方发行。** 私钥只位于仓库外临时目录，构建结束后删除。

### 修复

- Release / startup 测试夹具原先固定 `0.2.0`，导致合法 RC checkout 的完整脚本回归失败。改为读取 `VERSION`；稳定升级用例显式建立稳定版本夹具，增加 RC 安装与 RC Pre-release 标志回归。
- 恰好 20 MiB 的合法附件原先因 multipart 头部超过同为 20 MiB 的请求总上限而返回 413。请求总上限改为 25 MiB，与边缘 Nginx 已有 `25m` 配置一致，单文件默认上限保持 20 MiB。新增真实 Tomcat HTTP 集成测试，验证最大文件上传、下载哈希以及多 1 字节拒绝；修正部署文档中对 Nginx 默认上限的错误描述。
- 在 [部署指南](deployment.md) 增加 v0.1.1 的 **Manual Migration Required** 步骤，明确旧目录 / 卷保留、匹配数据库凭据与会话密钥、独立目标卷、恢复前安全备份及失败处理。

### 本地结果

| Gate | 结果及实际证据 |
| --- | --- |
| Backend | JDK 21，`./mvnw test` 和 `./mvnw package` 均 PASS；最终 18 份 Surefire 报告共 114 tests，0 failures / errors / skipped，真实 PostgreSQL / Flyway / JPA 校验 |
| Frontend | Node 22，`npm ci`、`npm run type-check`、`npm run build` 均 PASS |
| Compose / 静态 | 生产与开发 Compose、真实 Nginx 代理回归、Bash / PowerShell 解析、actionlint、四版本源校验、`git diff --check` PASS |
| Script regression | main 与 RC 快照完整套件各 30 项 PASS，0 skipped；包括 macOS 原生 PowerShell 7.4.13 签名与配置用例、真实 Docker 代理用例；提交前 main 完整套件再次 PASS |
| Release build / assets | 最终修复快照真实 Docker build / pull、离线镜像、94 个保护文件、六项资产、两份 Ed25519 签名、归档 SHA-256 / 安全解压 PASS；无 `.env`、Git、数据、附件、备份、日志、node_modules 或签名私钥 |
| Integrity | 正常包 PASS；文件改 1 byte、缺失文件、篡改清单、篡改签名、错误公钥、缺失清单均验证失败，生产 start 在生成配置或创建容器前拒绝 |
| Clean deployment / setup | 外部资产验证后解压至独立目录，独立数据库及附件卷，install / start PASS；新库无 Demo Seed，真实 HTTP 创建组织和 ROOT，再次初始化返回 409，浏览器 `/setup` 转向已初始化入口 |
| Business | 真实 HTTP 完成成员、组织单位、项目成员、任务状态、评论、附件、审批提交与批准、通知与已读、全局搜索、数据中心、审计；通过 Edge 验证任务抽屉 deep link、刷新、关闭、后退 / 前进和搜索跳转 |
| Permissions | ROOT / ADMIN / MEMBER 及非项目成员验证 PASS；管理操作、跨资源 ID、评论 / 附件下载 / 审批 / 通知范围、缺失 CSRF、自批、归档写入均拒绝；普通安全事件修改 / 删除无入口；禁用账号使原会话 401 |
| File size boundary | 最终签名包经 HTTPS / Nginx 上传恰好 20 MiB 并下载比对字节 / SHA-256 PASS；20 MiB + 1 byte 返回 413，已有文件仍可读取 |
| Backup / restore | 含真实业务数据和 20 MiB 附件的一致性备份 PASS；格式、校验值、私有权限与无签名私钥检查 PASS；另一新目录和全新数据卷实际 restore，登录核对 User / Organization / Project / Task / Approval / Comment / Attachment 全部 PASS，通知、审计和访问范围保留 |
| Persistence / session | 最终恢复环境实际 stop → start，再 restart，七类数据及两份附件字节 / 哈希保留；`.env` 与 TLS 哈希不变；原 servlet 会话返回 401，重新登录成功 |
| Status / doctor / logs | 真实生产容器、HTTPS、API / 数据库健康、签名身份和附件存储诊断 PASS；logs 显示真实迁移和请求记录 |
| Development mode | 独立源码、开发数据库 / 端口实际启动 API + Vite，明确 Development Build，不要求发行签名；源码改动可见，退出清理自有进程 |
| UI | Edge 实际截图检查 1440×900、1280×800、1024×768、1024×600；短视口侧栏可滚动到审计入口，任务抽屉和真实数据页面可用；viewport 已重置。最终重建包的前端 dist 哈希与已检查版本一致 |
| Legacy schema | 下载并核对 v0.1.1 官方镜像归档 SHA-256，启动旧 API 并通过 HTTP 建立业务数据；导出后恢复到最终 RC 的独立新卷，七类数据与访问范围 PASS；八项 Flyway 版本 / checksum 不变且校验成功，历史 SQL 与 v0.1.1 完全相同 |

本地证据保存在 Git 忽略的 `.ai-local/rc-validation/`，每项命令有日志、退出码和运行时间。最终资产在 `release-rc1-fixed/assets/`；最终恢复和迁移环境分别为 `easyoa-rc-fixed-restore` 与 `easyoa-rc-fixed-migrated`。测试使用合成数据，原有开发数据库卷未使用。备份含部署秘密，仅供本机私有保存，不随代码发布。

### 当次正式 RC 发布阻塞（历史）

通过已登录 Edge 查看仓库 Actions 配置：Repository / Environment Secrets 均为空，Repository / Environment Variables 均为空；仓库也没有 `integrity/release-public-key.pem`。

1. **Missing GitHub Secret: `EASYOA_RELEASE_SIGNING_KEY`。** 维护者需在仓库外生成并安全保管官方 Ed25519 私钥，将其配置到此 Actions Secret，不能使用本地已删除的测试密钥。
2. **缺少官方公钥与信任依据。** 提交匹配的 `integrity/release-public-key.pem`，或设置 Repository Variable `EASYOA_RELEASE_PUBLIC_KEY`，并独立公布 DER SHA-256 指纹。
3. **Official Asset Verification 未完成。** 缺少上述配置，因此未准备主分支 RC 版本、未创建 / 推送 `v0.2.0-rc.1` Tag，未触发 Release Workflow，未创建 GitHub Pre-release。正式六资产上传、重新从 GitHub 下载、验证及干净安装尚无真实证据；本地测试包和发布 API 测试替身不能替代。

### 已知限制及后续

- v0.1.1 → v0.2.0 必须手动迁移；本次已经实测，未宣称一键升级。旧 v0.1.1 Nginx 的 location 头部覆盖会发送含下划线的 upstream Host，导致旧 API 400；为了准备旧版测试数据，只在隔离旧环境显式补齐转发头。旧 Tag / 官方镜像不变，当前版本原有代理修复及其真实回归已通过。
- 当前离线镜像为 linux/amd64；Windows backup / restore / upgrade 明确不支持。macOS 的原生 PowerShell 验证不等于 Windows Docker 生产启动验收；原生 Windows 脚本结果仍由普通 push 的 GitHub CI 提供。
- MINOR：审计页文案把普通审计与永久安全事件统称为无删除入口，应说明 ROOT 受控审计清理例外；API 权限与永久安全事件边界已通过，文案延后。
- Deferred to v0.2.1：会话 / TOTP 加密密钥用途分离、Playwright 自动化、Dependabot、CodeQL、SBOM，以及上述小文案修正；本次未扩展这些范围。

**当次结论：NOT READY FOR v0.2.0。** 本地产品验收通过；官方签名配置、真实 RC 发布及官方下载资产验收仍是阻塞项。保持 README 待发布状态，不发布无签名包，不跳过任何门禁。


## 官方 v0.2.0-rc.1 发布（2026-10-11）

用户已完成官方签名配置；本次 `main` 的 VERSION、Maven、前端 package / lock 已同步为 `0.2.0-rc.1`，README 和部署指南明确标为 Release Candidate / Pre-release，Stable v0.2.0 尚未发布。本次不增加业务功能，不修改数据库迁移或权限规则。

- 已通过 Edge 在 Repository Secrets 中确认 `EASYOA_RELEASE_SIGNING_KEY` 名称存在；未读取或修改 Secret 值。密钥与公钥是否匹配由实际发布 Workflow 的 fail-closed 签名 Gate 核实。
- 用户提交的 `integrity/release-public-key.pem` 可解析为 Ed25519，DER SHA-256 指纹为 `f0df9322271978aa70628f5f3090648a625f8a42c089075d597577e88235028b`，已记录在 [信任说明](../integrity/README.md)。未生成或更换官方密钥。
- 仓库扫描找到的 15 个 `.key` 均为 Git 忽略的隔离验收 TLS RSA 私钥，与官方 Ed25519 指纹不同；已跟踪文件没有私钥 PEM 头，Git 历史路径没有私钥、`.env` 或 `.ai-local`。这些测试 TLS 文件不会加入提交或资产。
- Release 仍只接受 Tag push；`v*.*.*` 的 `*` 可匹配 RC 后缀，符合 [GitHub filter pattern](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#filter-pattern-cheat-sheet) 语义。发布脚本将带预发布后缀的 Tag 设为 `prerelease=true`，公钥优先使用仓库文件。

远端 Tag、Release、官方资产和部署状态将在真实执行后追加，不以本地或测试替身结果代替。

### RC Prep 本地 Gate

JDK 21 下 `./mvnw test` 和 `./mvnw package` 均成功，每次实际执行 114 tests，0 failures / errors / skipped；最终 18 份 Surefire XML 核对一致，jar 构建元数据为 `0.2.0-rc.1`。Node 22 下 `npm ci`、`type-check`、`build` 均成功。完整脚本回归 30 tests，0 failures / errors / skipped，含原生 PowerShell 签名与配置测试以及真实 Nginx 代理测试。生产 / 开发 Compose、全部 Bash / PowerShell 解析、actionlint、`version.py --tag v0.2.0-rc.1`、文档链接和 `git diff --check` 均通过。

本地首次静态检查使用了不存在的临时 PowerShell 文件路径，因此该检查退出 64；改为实际解析脚本后完整静态 Gate 退出 0。未修改产品代码或把失败改为 Skip。日志保存在 Git 忽略的 `.ai-local/rc-validation/official-rc-*`，不进入发行资产。

### 真实 GitHub 发布与官方下载验收

Annotated Tag `v0.2.0-rc.1`（Tag object `9e2b3433290a4ecb8a8153bde10e1283e94c25e8`）已推送，指向 RC Prep Commit `23756c914b931331d49989a473e3b67b3e96349c`。推送 Tag 前，[main CI](https://github.com/YEXIAONAN/EasyOA/actions/runs/38113966579) 的六个 Job 全部成功。随后真实 Tag push 触发 [Release Workflow](https://github.com/YEXIAONAN/EasyOA/actions/runs/38114106270)，validate、复用 CI 的六个 Job 和 publish 共八个 Job 全部成功。

Actions 使用已配置的官方 Secret 和仓库公钥，完成密钥匹配、镜像构建、组装、清单与归档 Ed25519 签名、六资产自检、Draft 创建、上传核对及自动发布。[EasyOA v0.2.0-rc.1](https://github.com/YEXIAONAN/EasyOA/releases/tag/v0.2.0-rc.1) 为非 Draft 的 **Pre-release**。Release Notes 自动提供 v0.1.1 至该 RC 的完整 Changelog；未手工创建 Release 或补传资产。

GitHub API 列表准确包含六个已上传资产：

```text
EasyOA-v0.2.0-rc.1.tar.gz
EasyOA-v0.2.0-rc.1.tar.gz.sha256
EasyOA-v0.2.0-rc.1.tar.gz.sha256.sig
manifest.sha256
manifest.sig
release-public-key.pem
```

这些资产全部从 GitHub Release 的下载 URL 重新下载到新目录，逐个核对 GitHub 记录的大小和摘要。归档共 361,379,831 bytes，下载传输一度中断，HTTPS 断点续传完成后重新核对整个文件，而不是验收部分下载。`shasum -a 256 -c` 和两份独立 Ed25519 验签均成功。归档 SHA-256：

```text
17258984cce1439f7e9a371dbd27acf826064906ed27a1468a328e7d04f1b313
```

下载公钥的 DER SHA-256 与发布前保存的用户提交公钥及其指纹一致：`f0df9322271978aa70628f5f3090648a625f8a42c089075d597577e88235028b`。仅在这些外部检查通过后安全解压；包内 manifest / signature / public key 与外部资产字节相同，`./easyoactl verify` 显示 Official / VERIFIED，94 个保护文件全部一致，113 个归档项未发现禁止打包内容。实际 jar 的 version、release-key-fingerprint、source-ref 分别为该 RC 版本、官方指纹和 RC Tag。

```text
Tag Trigger Verified: YES
GitHub Release Creation Verified: YES
Release Assets Upload Verified: YES
Signature Generation Verified: YES
Private Key Exposure: NO
GitHub Asset Re-download: YES
Checksum Verification: YES
Signature Verification: YES
Public Key Fingerprint Match: YES
Official RC Clean Install: YES
```

未在 Git、发行资产或发布日志中发现 Release Private Key；API 镜像运行环境没有 signing secret，镜像历史没有私钥 PEM，Docker 构建只接收公钥指纹与源码引用。正式私钥未被读取到本机，也未修改 GitHub Secret 或官方 Key。

### 官方包运行与运维

官方下载包使用新目录 `official-clean-install`、新 Compose 项目 `easyoa-official-rc1`、全新 PostgreSQL / 附件卷、HTTP 18182 / HTTPS 18445 端口安装，使用新生成的随机部署凭据，生产种子关闭。仅沿用先前本机测试的 localhost TLS 证书，未沿用旧 RC 配置或业务数据。`install`、`start`、`status`、`doctor` 均成功，四个服务健康；新库 Setup required 为 true，组织和 ROOT 初始化、首次登录成功，再次 Setup 返回 409，初始化时目录仅含新 ROOT。

真实 HTTP 完成成员、组织、项目、任务状态、评论、附件上传与下载、审批提交与批准、通知 / 已读、搜索、审计和数据中心；自批、缺失 CSRF、跨项目资源 / 附件访问、管理越权、归档写入及禁用旧会话均按预期拒绝。Edge 真实 About 页面显示 `EasyOA Community Edition`、`v0.2.0-rc.1`、`AGPL-3.0-only`、`YEXIAONAN` 和「官方签名版本」；API 同时返回 `Official` / `signatureVerified=true`，源码入口指向 `https://github.com/YEXIAONAN/EasyOA/tree/v0.2.0-rc.1`。初始化后 Edge 的 `/setup` 刷新转向登录入口。

官方环境执行真实 `backup`，格式 1、VERSION、校验值和 700 / 600 私有权限验证成功。鉴于正式包的信任锚和 jar 与先前临时签名构建不同，本次重新完整恢复：另行从官方下载归档安全解压 `official-restore-install`，使用新项目 `easyoa-official-rc1-restore` 及另一组全新卷，恢复前确认 Setup required 为 true；原项目停用以避免端口冲突。`restore --yes` 先生成目标空库安全备份，再导入真实业务快照，健康检查成功。重新登录核对 User、Organization、Project、Task、Approval、Comment、Attachment、附件字节 / SHA-256、通知、审计及越权拒绝全部通过。

Windows 原生 CI 发现 30 tests，16 项执行成功，14 项按 Bash / Docker / Unix 平台条件跳过；原生 PowerShell 签名、配置保留和所有脚本解析成功。真实 Windows Docker 生产启动仍未验收，不能由这些脚本结果代替。


恢复后的 `stop → start` 及 `restart` 均完成，七类业务数据、附件字节 / SHA-256、通知、审计和访问范围保留，`.env` / TLS 哈希不变；原 servlet Cookie 返回 401，重新登录成功。再次 `doctor` 及公开 About 核对通过，身份仍为 `Official` / `signatureVerified=true`。两组官方测试环境均停止服务并保留目录、备份与四个独立数据卷；未删除用户原有数据卷或重写历史迁移、Tag、Release。

本机证据在 Git 忽略的 `.ai-local/rc-validation/official-*`，私有备份不提交。RC Prep 四版本源及 annotated Tag 保持 `0.2.0-rc.1`，不创建 Stable `v0.2.0`。此前三个远端未验证项和正式资产阻塞现已由真实执行消除。

**Release Blockers：无。Final Decision：READY FOR RC TESTING。** RC 仍需实际使用观察，不能视为 Stable 发布授权。已知限制继续适用：linux/amd64 单架构、Windows 运维命令与生产实测范围、v0.1.1 手动迁移；Deferred to v0.2.1 保留会话 / TOTP 密钥用途分离、审计页小文案、Playwright、Dependabot、CodeQL、SBOM，本次未实现。

## 2026-10-19 可靠性与安全本地修复

本轮基线经 `git fetch origin` 确认为 `main / origin/main = 3d42173`；独立本地分支为 `waiting/reliability-security-fixes`。原有未跟踪文件 `docs/local-development.md` 保留且未修改。VERSION、Maven、前端 package / lock 的产品版本继续为 `0.2.0-rc.1`，V1–V8 历史 SQL 不变。以下是本地修复证据，**已发布 RC 资产没有被替换，也未执行 push、merge、Tag、Release 或生产操作**。

### 确认的问题及修复

| 问题 | 基线证据 / 触发条件 | 本轮行为与验证入口 |
| --- | --- | --- |
| 移除项目成员后任务范围未收敛 | 真实 PostgreSQL 下，主负责人 / 副负责人 / 协作者移除后列表仍返回原任务，分页总数应为 2 却为 3；空分页另有总数错误为 0 | 任务关系与当前项目可见性同时过滤，列表 / count / 工作台统一；历史任务责任与审计保留，通知生成及历史通知查询也收敛。`RemovedProjectMemberIntegrationTest` 同时检查管理员读取、项目管理角色分离、后续期限扫描及回复旧评论不会给已移除成员发新内容 |
| ALL 会签并发停滞 | 两个独立事务在实际审批人查询后用屏障同步；旧服务两次返回成功，两行均通过，但实例实际仍为 PENDING | 所有审批写命令先锁实例、再复查权限 / 状态。详情返回 commandVersion，命令携带 expectedVersion，防止重复请求误批下一节点或重新提交后的申请。`ApprovalConcurrencyIntegrationTest` 覆盖 ALL、ANY_ONE、同意 / 拒绝、重复提交、连续节点过期请求、撤回、退回及转交竞争；终态动作 / 审计 / 通知只产生一次 |
| TOTP 密钥耦合与恢复缺口 | 源码仍从会话密钥派生 v1 加密密钥；启用管理员强制 MFA 后，ROOT 重置的目标未绑定账号会被原登录策略拒绝。原实现解密失败已拒绝认证，本轮没有将其描述为认证绕过 | 独立版本化 AES-GCM 密钥、显式 v1 读取、受控全量迁移、503 诊断，保留拒绝认证；新增哈希一次性恢复码、限流、安全事件及十分钟受限重新绑定。恢复中仅密码不能抢占绑定；ROOT 重置与码恢复的信任边界分开 |
| 项目概览的分页统计 | 源码只数前 100 条的分类、逾期和阻塞，却使用分页 total 作分母，超过 100 条即不完整 | 后端一条聚合查询，全量已生效顶层任务作为分母；子任务排除、待派发单列、驳回不计、DONE / CLOSED 为已结束。`ProjectTaskStatisticsIntegrationTest` 覆盖 120 条、空项目、五种状态、子任务、待派发 / 驳回、依赖、逾期、合法成员与越权边界 |

新增 `V9__mfa_recovery.sql`，仅添加用户重绑 / 恢复中标记、受限会话标记、恢复码哈希表和独立 MFA 尝试表；不在 SQL 中读取部署密钥或重写旧密文。迁移与恢复步骤见[部署指南](deployment.md#totp-旧部署迁移与密钥轮换)，接口、统计与限流口径见[开发指南](DEVELOPMENT.md#本轮可靠性边界)。

### 验证范围

最终命令退出状态和报告已核对；以下日志保存在本机 Git 忽略目录 `.ai-local/reliability-validation-20261019/`，不把秘密、测试库或备份提交到仓库。

| 检查 | 本轮结果 |
| --- | --- |
| 原始基线 `./mvnw test` | 114 tests，0 failures / errors / skipped |
| 修复后 JDK 21 `./mvnw test` / `./mvnw package` | 两条命令均退出 0，各 145 tests，0 failures / errors / skipped；最终 package 的 25 份 Surefire XML 汇总一致。日志为 `backend-test.log` / `backend-package.log` |
| 数据库与加密 | Testcontainers PostgreSQL 16，完整 Flyway / JPA validate；V8 含数据升级，核对原 8 份 checksum；实际 pg_dump / pg_restore 保留 MFA 与恢复状态；旧 / 新密文、错误密钥、损坏 / 缺失、独立会话密钥轮换、上一独立密钥、迁移整批回滚与重复迁移均有用例 |
| MFA 恢复 | 正确密码与一次性码、错误密码、同码并发单次消费、重放、码重新生成、强制策略 / ROOT 重置、已有会话 / 受限会话、过期、CSRF、验证失败计数持久化与 429 均覆盖 |
| 前端 Node 22 | npm ci、严格应用 / 测试类型检查、12 项 Vitest 组件 / 路由测试、build 通过。仅增加测试工具，原有锁定依赖版本未升级 |
| 脚本与配置 | 完整 33 项脚本测试通过，0 skipped；含 macOS 原生 PowerShell 7.4.13、真实 Docker Nginx 代理、独立密钥生成、已有配置保留、错误配置阻断、旧备份预检阻断与环境覆盖隔离。生产 / 开发 Compose、Bash / PowerShell 解析、四版本源检查通过 |
| 运行与 OpenAPI | 固定 jar + 独立本地 PostgreSQL + 实际 Vue 页面验证；最终 package 的 jar 再启动并通过健康、ROOT TOTP 登录、120 条统计、成员撤权与无 Secret 的 MFA 状态冒烟。开发 OpenAPI 实际返回新统计 / 恢复码路由和审批 expectedVersion 契约；prod 文档关闭配置保留 |
| 浏览器 | Tabbit 实际检查 1440×900、1280×800、1024×600 项目概览：120 总数、40 已结束、33%，无页面横向溢出；短视口导航可达。移除成员后焦点刷新使“我的任务”从 80 降为 0；管理员重绑前 API 403、确认并重新 TOTP 登录后 200；恢复码登录只进入受限页，同码重放明确拒绝。明文 Secret / 恢复码没有写入公开截图 |

并发用例均使用独立事务与同步屏障，不用固定 sleep 制造时序。前端组件测试模拟 API；上述浏览器运行证据是补充，当前没有仓库级 Playwright 全站端到端套件。截图、开发 OpenAPI、Surefire XML、`verification-summary.json`、最终 jar 冒烟结果 `runtime-smoke.json` 和通过日志在上述本机目录，公开截图说明仍标明历史构建，不用旧截图代替本轮证据。验证后已停止本轮 API / Vite、删除本轮临时 PostgreSQL 容器与测试数据、关闭临时浏览器页面并移除生成的私有运行配置，未操作用户已有开发卷。

### 早期失败及纠正

- 修复前有效审批复现的失败为真实产品问题：期望 APPROVED，实际 PENDING；移除成员三种责任角色的范围失败也实际复现。日志分别保留为 `approval-race-before.log` 与 `reproduction-tests.log`。
- 初版复现夹具的接口 spy `callRealMethod`、空审批表单、合成密钥字节数等设置错误已纠正，不计作产品复现；最终审批回归不使用该 spy，只通过真实命令与事务屏障竞争。
- 原有“转交后审批返回 403”预期调整为明确的重复 / 过期 409；强制 MFA 原“拒绝登录”预期调整为受限绑定会话，并新增普通业务拒绝断言，没有放宽业务授权。
- 开发脚本进程就绪用例在同时运行多个 JVM / Docker 测试时曾超过旧 15 秒窗口，单独复测通过；改为有截止时间的 45 秒就绪等待，进程提前退出仍立即失败，最终完整脚本套件通过，没有跳过失败用例。
- 初次页面联调与 Maven 共用 target 目录，重编译造成临时 NoClassDefFoundError；改用隔离目录中的固定 jar 后重新验证。前端竞态保护的一次误替换影响两个成员刷新方法，严格类型检查捕获后已恢复并重新验证，未靠放宽 TypeScript 通过。
- 最终 jar 冒烟脚本曾误把不可见项目的既有 404 预期写成 403，并把登出的无 data 响应按业务对象读取；修正脚本后同一最终 jar 完整复测退出 0，未放宽产品授权或修改服务代码。

### 交付与正式发行门禁

本轮交付本地代码、测试、配置示例与文档。旧部署需先做安全备份，显式加入独立 TOTP 密钥与原 v1 解密密钥，在隔离恢复库演练后再开启受控迁移；旧密钥仅在在线密文已迁完、所有仍保留的备份都有可验证恢复路径时才能移除。丢失匹配密钥不能靠重置随机值修复。自定义审批客户端需适配 expectedVersion，绑定确认客户端需处理一次性 recoveryCodes。

正式发布前仍需维护者审查代码与版本安排，单独授权后运行远端 CI、签名新包、从发行资产重新下载 / 验签、干净安装、包含 MFA 的数据库 + 附件 + 私有配置完整备份恢复和旧部署升级演练。本轮没有生成新的官方签名资产、没有验证原生 Windows Docker 部署、没有操作真实生产数据。现有 linux/amd64 发行范围、Windows 运维命令限制和安全事件链并发分叉等已知边界继续适用；本轮不是全产品安全审计。时间线、模板新功能、站外通知、Dependabot / CodeQL / SBOM 等没有扩展。

## v0.2.0 Stable 发布准备（2026-12-01）

v0.2.0 在 v0.2.0-rc.1 基础上合并成员移除后的任务 / 通知范围、审批并发与过期请求保护、MFA 密钥迁移 / 恢复、项目全量统计、归档项目只读，以及会话与通知查询优化。本次只调整版本、文档和发布前验证，不新增业务功能，不修改 V1–V9 历史迁移。VERSION、Maven、前端 package / lock 已同步为 `0.2.0`。

| 检查 | 本轮结果 |
| --- | --- |
| 后端 JDK 21 `./mvnw test` | 150 tests，0 failures / errors / skipped；Testcontainers PostgreSQL 16 |
| 后端打包 | `./mvnw clean package -DskipTests` 成功，`easyoa-api-0.2.0.jar` 生成；首次打包因本机 `target` 残留重复主类失败，clean 后通过，未修改产品代码 |
| 前端 Node 22.23.3 | `npm test` 12 tests；严格应用 / 测试类型检查与 `npm run build` 通过 |
| 脚本回归 | 33 tests，0 failures / errors；4 项原生 PowerShell 用例在本机因缺少 PowerShell 跳过，由 CI Windows Job 覆盖 |
| Compose | 生产 / 开发 Compose 使用 `.env.example` 插值校验通过 |
| 版本与空白 | `version.py --tag v0.2.0`、`git diff --check` 通过 |

本机默认 `python3` 为 3.9，低于项目要求的 3.11；以上脚本 Gate 使用 `python3.12` 执行。

### 远端发布与资产复核（2026-12-01）

`main` 已从 `3d42173` 快进到 `1cdb419`，annotated Tag `v0.2.0` 已推送。Release Workflow [46624071972](https://github.com/YEXIAONAN/EasyOA/actions/runs/46624071972) 的 `validate`、六项 CI 与 `publish` 共 8 个 Job 全部成功。首次运行时 macOS 启动脚本 Job 未执行任何 step，等待约 15 分钟后被取消，`publish` 因此跳过；未修改代码，重跑全部 Job 后通过。

[EasyOA v0.2.0](https://github.com/YEXIAONAN/EasyOA/releases/tag/v0.2.0) 为普通 Release（非 Draft、非 Pre-release），发布于 2026-12-01，六项资产全部上传：

| 资产 | 字节 |
| --- | --- |
| `EasyOA-v0.2.0.tar.gz` | 373798760 |
| `EasyOA-v0.2.0.tar.gz.sha256` | 87 |
| `EasyOA-v0.2.0.tar.gz.sha256.sig` | 64 |
| `manifest.sha256` | 10247 |
| `manifest.sig` | 64 |
| `release-public-key.pem` | 113 |

从 GitHub 重新下载后完成独立复核：发布公钥 SHA-256 为 `e2c69ba57ddfd64386879d4533ef9ffb806c5daf4d62db7c067f3835683ed7ff`，与仓库 `integrity/release-public-key.pem` 一致；`manifest.sig` 与 `EasyOA-v0.2.0.tar.gz.sha256.sig` 均通过 Ed25519 验证；归档 SHA-256 为 `8799d9fdf2b9ca89b68010ef8b813235e38eaa9edf669e4e7097c7e8bc35e684`，与发布校验值一致；包内 `integrity/manifest.sha256`、`integrity/release-public-key.pem` 与下载副本哈希一致；`./easyoactl verify` 通过（98 个受保护文件，签名有效）。归档 117 个条目，包含 API jar、前端 dist、`release-images.tar.gz`（nginx 1.27-alpine、postgres 16-alpine 与两个 v0.2.0 服务镜像）、Compose、脚本和完整性元数据，未发现 `.env`、`.git`、私钥、`.ai-local`、`node_modules` 或 `target`。

干净安装、启动 / 健康检查、数据库 + 附件备份恢复和 v0.2.0-rc.1 升级演练未在本轮执行，不作为已完成项记录。
