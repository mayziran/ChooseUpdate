# ChooseUpdate

同一个 App 可能同时在 Google Play 和 OPPO / 小米应用商店上架，包名相同，但两边版本不同。哪个商店先更新，另一个就可能覆盖安装，更新来源很混乱。

ChooseUpdate 会找出这些两边都有的 App，让你指定以后只从哪一边更新。选定后，另一边商店不再提示这个 App 的更新，也不会覆盖安装。

也可以不依赖自动检测，手动把任意 App 加入隐藏名单，单独选择要屏蔽哪一边的更新，并支持备份和还原名单配置。

## 能做什么

- 自动检测 Play 与当前国内商店共同收录的应用
- 每个应用选择 `Play`、`官方`、`停更` 或 `不设`
- 手动维护“对 Play 隐藏”和“对国内商店隐藏”两份名单
- 备份、还原和清理已卸载应用的残留规则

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

## 致谢

- [AppMarket](https://github.com/YXBwbWFya2V0/AppMarket)
- [Trove](https://github.com/BeiChen-CN/Trove)
- [Aurora Store](https://github.com/whyorean/AuroraStore)
- [gplayapi](https://gitlab.com/AuroraOSS/gplayapi)
- [UpdateLocker](https://github.com/Xposed-Modules-Repo/ru.mike.updatelocker)
- [libxposed/api](https://github.com/LSPosed/LSPosed)

## 许可

GPL-3.0-or-later，见 [LICENSE](LICENSE)。
