# 白泽子智能体适配

本实现对照 dsh-Go 提交 `8f17d2cd32f0eacdeb09de81321333002d2ef600` 的子代理设置、会话层级界面和运行时使用的 `@deepseek-ai/dsh-subagent`、`dsh-tool-subagent`、`dsh-tool-subagent-control` `0.3.0-rc.2` 行为，在白泽原生 Kotlin 与 Compose 执行栈中实现。

参考来源包括 [子代理设置](https://github.com/ccch1mneyyy/dsh-Go/blob/8f17d2cd32f0eacdeb09de81321333002d2ef600/app/lib/ui/engine_settings/subagent_settings_page.dart)、[会话顶部入口](https://github.com/ccch1mneyyy/dsh-Go/blob/8f17d2cd32f0eacdeb09de81321333002d2ef600/app/lib/ui/agents/header_agents.dart) 和 [会话层级状态](https://github.com/ccch1mneyyy/dsh-Go/blob/8f17d2cd32f0eacdeb09de81321333002d2ef600/app/lib/state/agents_state.dart)。没有将 Flutter 或 Node.js 运行时嵌入 APK。

- 主会话可同步派发，也可通过 `background=true` 后台派发。后台任务完成后自动回传，主代理在结束前等待结果并汇总。
- `list_agents` 显示本轮任务层级、状态、模型与轮次。`wait_agent` 领取后台结果，`send_message` 向运行中的任务补充指令，`interrupt_agent` 停止任务。已结束的本轮直属后台任务可用 `send_message` 续接。
- 子代理历史保存到 Room，可在后续轮次使用原有 `subagent(resume=...)` 恢复。`fork=true` 复制父会话已完成的历史，新建独立任务使用干净上下文。
- 模型选择按服务商分组多选授权，启用时至少保留一个可用模型。模型可用 `list_subagent_models` 查询授权路由和推理强度。显式路由必须使用成对的 `provider` 和 `model`。续接保留实际模型和推理强度，失效或取消授权时返回明确错误。
- 设置支持一至三层委派。只读限制逐层继承。顶层并发满额时排队，下级同步委派在容量不足时返回错误并要求直接完成，防止父任务持有并发名额时相互等待。
- 自动步数是白泽扩展，默认启用。主代理根据子任务建议 `max_steps`，执行器限制在用户配置的 8–64 轮上限内。遗漏建议时，短只读任务使用较小预算，其他任务沿用上限。关闭自动模式后使用固定预算。每轮可包含多个工具调用，最后一轮留作汇报。
- 聊天顶部提供子代理数量入口和分层列表，可查看实际模型、轮次、Token、输出及工具记录，并独立停止任务。长会话按需恢复较早任务和被传输预算裁剪的分支。父任务 Token 总数包含下级用量，避免会话总数重复累计。

Android 适配保留了白泽的进程级并发池、资源隔离和取消链。后台控制面板属于当前主运行。跨轮次及已结束的下级任务通过 `resume` 恢复，子代理向更下级的委派采用同步执行。停止父任务会取消其下级。这些行为与 DSH 常驻运行时有所差异。
