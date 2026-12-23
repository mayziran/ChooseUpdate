# ChooseUpdate

检测 Google Play 与 OPPO / 小米应用商店共同收录的应用，并为 LSPosed 模块维护“不要更新”的隐藏名单。

- 包名：`io.github.mayziran.chooseupdate`
- 模块 API：LSPosed / libxposed 102
- 最低 Android：8.0（API 28）

## 用法

1. 打开 ChooseUpdate，在「设置」选择 OPPO 或小米应用商店。
2. 回到「共有应用」，点「开始检测」。
3. 给需要处理的应用选择更新来源：
   - `Play`：国内商店不再提示更新
   - `官方`：Play 不再提示更新
   - `停更`：两边都不提示更新
   - `不设`：不处理
4. 点右上角「保存修改」。
5. 强行停止 Play / OPPO / 小米商店，再重新打开。

「隐藏名单」可查看或手动补充两份名单。手动添加且不属于共有应用的项目会置顶并标红。

「设置 → 备份与还原」可选择并授权一个目录，把当前隐藏名单、排除列表和国内商店选择备份成 JSON；需要时从同一目录还原，再点右上角保存。还原列表中长按备份可删除该文件。

## LSPosed

在 LSPosed 中启用 ChooseUpdate，勾选：

- `com.android.vending`
- 当前国内商店：
  - OPPO：`com.heytap.market`、`com.oppo.market`
  - 小米：`com.xiaomi.market`

可以在「设置 → LSPosed 模块 → 复制作用域」复制这些包名。

模块只做版本号伪装：在商店进程里把名单内应用的版本号改成极大值，让商店认为它已是最新；不会卸载、禁用或修改应用。

## 致谢

- [AppMarket](https://github.com/YXBwbWFya2V0/AppMarket)
- [Trove](https://github.com/BeiChen-CN/Trove)
- [Aurora Store](https://github.com/whyorean/AuroraStore)
- [gplayapi](https://gitlab.com/AuroraOSS/gplayapi)
- [UpdateLocker](https://github.com/Xposed-Modules-Repo/ru.mike.updatelocker)
- [libxposed/api](https://github.com/LSPosed/LSPosed)

## 许可

GPL-3.0-or-later，见 [LICENSE](LICENSE)。
