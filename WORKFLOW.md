# 工程闭环 SOP
## 0 任务边界
记录目标、受影响的平台、可改范围、验收条件、是否获准 push/构建/发布。运行：
```bash
git status --short --branch
git log -3 --oneline
git diff --stat
```
保留已有改动。仅在明确隔离后建立 QA 分支/工作树，禁用真正的生产账号/签名。不能使用未知工作树状态作覆盖依据。

## 1 根因 → 设计 → 实现
复现问题，查看实际入口、相关模块、状态和数据链路。按目标设计解决方案，给出至少一个可判定的测试。涉及性能先定相同负载和相同环境基线；功能失败先查实际日志。大型任务让不同执行者处理互不冲突的模块，并由负责人合并；避免多个 Agent 改同一路径。优先使用项目已有约定、依赖与测试。

## 2 测试/编译
```bash
python qa/run_checked.py --out qa-out/test.json -- <项目测试命令> <参数>
python qa/run_checked.py --out qa-out/build.json -- <项目构建命令> <参数>
```
尖括号是需要替换的示意。保存项目自身 JUnit/测试报告（注意数据及日志脱敏）。命令退出零不等于测试数量完整，须审查报告。禁止截断失败日志以假称全绿。

## 3 Android 原生截图（真实应用）
1. CI 选 API35 / x86_64 的已支持项目；需要其它 API/Ndk/ABI 时改 qa/project.json 和 CI 配置。
2. 必须预先验证无网络权限的 debug APK，启动全新 emulator 后开启飞行模式、禁用 Wi-Fi/数据，不联网，不注入生产凭证。
3. `qa/android_capture.py` 安装 APK → 选择 Activity（真实入口）→ 等待目标页面文字/UIAutomator 节点 → 真实 ADB tap/scroll（如需要）→ 检查坐标/顺序 → `adb exec-out screencap -p` → PNG + SHA256 + JSON。
4. 只在测试环境预置虚构状态。必要时项目创建 debug-only fixture，复用生产组件而非重画。将 evidence kind 填 native-fixture；正常 App 入口且虚构数据则填 native-app。不能声称真实远程配对或服务器联通。
5. GitHub Actions: 有权且工作流已在默认分支注册时执行：
```bash
gh workflow run qa-android.yml --ref <QA分支>
gh run list --workflow qa-android.yml --branch <QA分支> --limit 5
gh run view <run-id> --json headSha,status,conclusion,jobs,url
gh run download <run-id> --name android-ui-<run-id> --dir qa-out/download
python qa/verify_evidence.py qa-out/download
```
未有权不得发起。预先检查目标提交 SHA，成功才报告。若 GitHub 明确禁用 CI，停止并说明；KVM 缺失不可用时取替代测试环境。Artifact 上传的是隔离测试生成的成果，不是用户屏幕或真实账户数据。

## 4 桌面界面
浏览器实际渲染：启动项目已有 dev/test server（绑定 127.0.0.1），修改 qa/project.json 的 browser.url/actions 后执行：
```bash
python -m pip install playwright
python -m playwright install chromium
python qa/browser_capture.py --config qa/project.json --out qa-out/browser
python qa/verify_evidence.py qa-out/browser
```
Electron 真实窗口页面：先在项目测试目录安装项目原有依赖及 Playwright（见 qa/electron_capture.mjs 注释）；运行脚本，标注 electron-renderer，不声称原生窗口框架也被截图。原生 Windows 非 Electron 窗口：使用明确允许的独立测试 VM 和目标应用 PID，见 qa/windows-native.ps1。不得截取正在使用的真实个人桌面或私密窗口。
固定窗口尺寸、主题、语言、字体、fixture，观察布局、裁切、滚动、交互变化；对比图必须注明哪张是真实页面、哪张只是方案。

## 5 审查与交付
按 templates/REVIEW.md 检查 diff、根因、兼容性、安全、异常/取消恢复、发布范围。打开原始 PNG 检查，不只看代码或用 JSON 代替目视审查。必要时修复并重跑同环境同测试。最后按 templates/REPORT.md 报告具体结果和下载链接；不能将一张静态截图延伸成性能/业务实测。

## 6 发布（仅用户明确授权）
先读项目现有 release CI，确认版本和标签不存在，证书/包名/数据迁移不破坏覆盖安装；审批和签名密钥须由项目安全机制提供。使用模板检查发布后 assets、hash、实际包和流水线成功。未测试真机升级不能宣称已验证。发现已发布则先核对，不重复构建覆盖。

## 7 资源使用控制
跑前检查仓库可见性、GitHub Actions 额度/runner、当前流水线及是否已有合格同 SHA 结果。公共仓库标准 runner 计算免费；私有仓库按对应计划包含计算用量和实际超额费用；大型 runner 即使公共仓库也按费率计费。存储、缓存、artifact 留存和并发仍有约束。工作流仅手动触发、明确超时、artifact 留存 7 天，先预检与轻量测试再触发必要的完整构建。失败分析后才按授权重跑，禁止循环调度。参见 https://docs.github.com/en/actions/concepts/billing-and-usage 和 https://docs.github.com/en/actions/reference/limits 。
