package com.jamie.passvault;

/** 桌面图标色档入口（Purple）：真实 activity 子类而非 activity-alias，
 *  使系统层图标（启动 splash、指纹框、最近任务）取本色档图标，
 *  不再回落 application 的默认青绿。组件名与旧 alias 一致，
 *  覆盖安装后桌面快捷方式与启用状态按组件名保留。 */
public class MainAliasPurple extends MainActivity {
}
