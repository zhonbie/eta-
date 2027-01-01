# 白泽宠物包格式

对话界面悬浮宠物的导入包格式。设置入口：设置 → 内置功能 → 宠物。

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
| `name` | 是 | 显示名，1~40 个字 |
| `fps` | 否 | 帧率，1~30，默认 8 |
| `frames` | 是 | 状态 → 帧文件名数组；也可直接写数组（等同于只有 `idle`） |

状态键：`idle` 待机（必填）、`thinking` 思考、`tool` 工具运行中、
`done` 完成、`failed` 失败、`tap` 被点。别名 `working`/`success`/`error`/`click`
分别等同于 `tool`/`done`/`failed`/`tap`。缺失的状态自动回退到 `idle` 帧。
每个状态 1~60 帧，循环播放。

## 帧图建议

- PNG、透明底、正方形（建议 256×256），宠物脚底贴近画布底部。
- 像素风请关掉平滑缩放导出，保持硬边缘。

## 导入校验（超限会被拒绝并提示原因）

- zip 内最多 200 个文件，只收根目录 `pack.json` 与 `.png`；
- 单帧 ≤ 2MB，`pack.json` ≤ 64KB，整包解压后 ≤ 10MB；
- 路径不许 `../`、绝对路径、反斜杠（防路径穿越）；
- PNG 校验文件头；`pack.json` 引用的每一帧必须真实存在于包内。

导入后存在应用私有目录 `filesDir/pets/`，长按设置页里的宠物可删除。
内置宠物：难安小兽 / 白泽像素 / 墨团猫为应用内 Canvas 自绘。白龙 GPT 使用真实动作包精灵图
（`app/src/main/assets/pets/bailong/`，待机呼吸休闲/思考冒泡/写代码/雀跃庆祝/垂头叹气冒汗/开心跃动，
原 640×360 12fps 抽帧压缩为 176 宽 6fps WebP）：素材来自 hunmer/aboutme-pets 的 `pets/gpt`，
基础立绘来自 lokicorvus/crosspet，按 **CC BY-NC-SA 4.0** 授权——署名、非商业性使用、相同方式共享。
老大自用；若白泽以后收费或公开分发，须遵守该许可（非商用 + 相同方式共享）或移除白龙素材。
