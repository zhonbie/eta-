package io.github.mangi.eta.config

/**
 * 聊天输入栏的权限档位（仿主流 Agent 客户端的三档权限选择）。
 *
 * - [READ_ONLY] 只查看：不向模型宣告任何工具，执行入口也统一拦截。
 * - [WORKSPACE] 工作区内修改：保留文件/终端/浏览/读取类工具，
 *   禁用操作设备界面、系统设置与启动应用的工具（近似映射，终端本身仍可达工作区之外）。
 * - [FULL] 完全访问：维持上游原有行为，仅受「工具列表」逐项开关约束。
 *
 * 默认 [FULL]，保证升级后不静默收紧既有用户的工具能力；用户在输入栏切换后持久化。
 */
internal enum class ChatPermissionMode(
    val persistedValue: String,
) {
    READ_ONLY("read_only"),
    WORKSPACE("workspace"),
    FULL("full"),
    ;

    companion object {
        fun resolve(persistedValue: String?): ChatPermissionMode =
            entries.firstOrNull { it.persistedValue == persistedValue } ?: FULL
    }
}
