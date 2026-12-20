# 参与贡献

感谢愿意改进 Markdown 阅读器。

## 提交问题

- 先搜索是否已有相同 issue。
- 说明 Android 版本、应用版本和复现步骤。
- 测试文档请移除客户、公司、姓名、路径和其他隐私信息。
- 不要上传 APK、签名密钥、密码或 GitHub Actions Secrets。

## 提交代码

1. 从 `main` 创建主题分支。
2. 保持修改聚焦，不混入无关格式化。
3. 运行 `.\gradlew.bat assembleDebug`。
4. 在真机或模拟器上验证 Markdown、本地图片、搜索、目录、收藏和阅读位置。
5. 在 Pull Request 中说明用户可见变化与测试结果。

涉及文档格式、权限、隐私和发布流程的修改应同时更新 README 或 PRIVACY。

## 提交内容

本项目不接受以下内容进入 Git：

- APK、AAB；
- `.jks`、`.keystore` 和 `keystore.properties`；
- 本地 SDK 路径；
- 真实客户文档；
- 从来源不明的渠道复制的图片、字体或代码。
