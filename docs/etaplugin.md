# Eta 插件包格式

`.etaplugin` 是一个声明式 JSON 文件，或者包含 `plugin.json` 的 ZIP。插件只声明工具别名并复用白泽已有的工具执行器，不运行包内脚本，也不携带 API Key。

```json
{
  "schemaVersion": 1,
  "id": "docs-shortcuts",
  "name": "文档快捷操作",
  "description": "把 MCP 查询映射成更容易调用的名字",
  "version": "1.0.0",
  "tools": [
    {
      "name": "search_docs",
      "description": "查询文档",
      "kind": "mcp",
      "target": "search_documents",
      "mcp_server_id": "my-docs-server",
      "parameters": {
        "type": "object",
        "properties": {"query": {"type": "string"}},
        "required": ["query"],
        "additionalProperties": false
      }
    },
    {
      "name": "read_file_short",
      "description": "读取文件",
      "kind": "local",
      "target": "read_file",
      "parameters": {
        "type": "object",
        "properties": {"path": {"type": "string"}},
        "required": ["path"]
      }
    }
  ]
}
```

`kind` 可用 `mcp` 或 `local`。`mcp` 的 `target` 必须是已启用 MCP 服务器中的原始工具名，`mcp_server_id` 用于在同名工具间消歧。`local` 的 `target` 必须是白泽已有的工具名。导入后可以在「设置 → 连接器与插件」单独启用或删除插件。聊天权限和工具开关会继续限制插件映射的目标工具。
