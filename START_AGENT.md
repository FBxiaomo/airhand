请先读取当前项目的 AGENTS.md 和 WORKFLOW.md，然后依据 qa/project.json 及 templates/INTEGRATION.md 接入实测。要求：
- 先核对当前工作树，不破坏已有改动。解释根因、方案取舍和具体验收标准，再动代码。
- 开发与审查职责分开；支持子代理就按真实能力分工；没有则依次做执行与独立复查。
- Android 真实 UI 用隔离模拟器 + ADB + UIAutomator，并通过 GitHub Actions 收集 PNG/verification.json；桌面真实 UI 用 Playwright/Electron 或经允许的测试 VM 窗口截图。不能用 HTML 模拟图充当原生实测。
- 真实截图必须确认目标页面、交互和布局断言，不能只是截到启动器或黑屏。审查实际 PNG。
- 使用真实运行结果（退出码、测试用例数、已测/未测范围、SHA）。不要编数据。CI 不允许时明确阻塞，不绕过限制。
- 未授权不 push、不发布、不访问真实账号、在线设备和私钥。先解决可独立完成的工作，最终按 templates/REPORT.md 交付。
