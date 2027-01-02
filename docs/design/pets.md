# 白泽宠物包格式

入口为「设置 → 内置功能 → 宠物」。支持旧版序列帧、DSH Go schema 1 图集和 Codex Pet。选择宠物后可在动作总览点播对应图集的任意动作。

## 包结构

一个 zip，根目录放 `pack.json` 和序列帧 PNG（可放子目录，如 `frames/idle_0.png`）：

```
my-pet.zip
├── pack.json
├── idle_0.png
├── idle_1.png
├── thinking_0.png
└── ...
```

## pack.json

```json
{
  "name": "我的宠物",
  "fps": 8,
  "frames": {
    "idle": ["idle_0.png", "idle_1.png"],
    "thinking": ["thinking_0.png", "thinking_1.png"],
    "tool": ["tool_0.png", "tool_1.png"],
    "done": ["done_0.png", "done_1.png"],
    "failed": ["failed_0.png"],
    "tap": ["tap_0.png", "tap_1.png"]
  }
}
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `name` | 是 | 显示名，1~100 个字 |
| `fps` | 否 | 帧率，1~30，默认 8 |
| `frames` | 是 | 状态 → 帧文件名数组；也可直接写数组（等同于只有 `idle`） |

状态键：`idle` 待机（必填）、`thinking` 思考、`tool` 工具运行中、
`done` 完成、`failed` 失败、`tap` 被点。别名 `working`/`success`/`error`/`click`
分别等同于 `tool`/`done`/`failed`/`tap`。缺失的状态自动回退到 `idle` 帧。
每个状态 1~240 帧，循环播放。

## 帧图建议

- PNG、透明底、正方形（建议 256×256），宠物脚底贴近画布底部。
- 像素风请关掉平滑缩放导出，保持硬边缘。

## 导入校验（超限会被拒绝并提示原因）

- ZIP 最多 1024 个条目。配置可放在根目录或一层子目录内，支持 PNG、静态 WebP 和文本署名文件。
- 图片不超过 12 MiB，配置不超过 512 KiB，整包解压后不超过 64 MiB。
- 禁用绝对路径、反斜杠和 `..` 路径段。导入时检查图片格式、尺寸及动作裁剪范围。

导入后存在应用私有目录 `filesDir/pets/`，长按设置页里的宠物可删除。
内置宠物为白龙 GPT 和人形白泽。人形白泽沿用用户提供的《白泽》参考图，经透明底抠图和轻量逐帧动画处理，资源位于 `app/src/main/assets/pets/baize/`。静态透明帧尺寸为 324×512，素材署名见第三方声明。

白龙 GPT 的帧图位于 `app/src/main/assets/pets/bailong/`。素材来自 hunmer/aboutme-pets 的 `pets/gpt`，基础立绘来自 lokicorvus/crosspet，按 **CC BY-NC-SA 4.0** 授权。

## 图集动作

设置中的动作总览显示动作名称、缩略图和帧数。播放中的动作卡片响应再次点击。聊天浮层使用工作状态和子代理数选择动作，空闲时按配置轮换待机动作。桌宠保留双击打开会话、长按和拖动，左右单击可触发不同动作。

白泽内置图集可用 `python3 scripts/make_baize_pet.py /path/to/baize-reference-cutout.png` 生成，依赖 Pillow。传入文件使用原始的 930×1560 透明底裁切范围，以便眨眼位置和其他效果对齐。
