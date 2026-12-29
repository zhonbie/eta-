---
name: tk-video
description: 使用 tk1688 平台的视频模型生成视频（muse-video / minimax-h3-video-2k / minimax-h3-video-1080p）。当用户要求生成视频、文生视频、图生视频时使用。
---

# tk1688 视频生成

## 前置条件
- 环境变量 TK1688_API_KEY 已配置（在 Eta 终端执行 export TK1688_API_KEY=你的令牌，或写入 ~/.bashrc）。
- 没有令牌时先提醒用户配置，不要索要令牌内容。
- 接口地址：https://api.tk1688.com/v1

## 可用模型
- muse-video：默认首选
- minimax-h3-video-1080p：1080p 输出
- minimax-h3-video-2k：2K 输出，更贵，用户明确要求高清时用

## 生成流程（在终端执行）
1. 提交任务：
   curl -s https://api.tk1688.com/v1/videos \
     -H "Authorization: Bearer $TK1688_API_KEY" \
     -H "Content-Type: application/json" \
     -d '{"model":"muse-video","prompt":"<用户的视频描述>","seconds":"8","size":"720x1280"}'
   从返回 JSON 里取 id。若返回 404，改用 /v1/video/generations 路径重试，并把实际可用路径记下来告诉用户。
2. 轮询状态（每 10 秒一次，直到 status 为 completed/succeeded）：
   curl -s https://api.tk1688.com/v1/videos/<id> -H "Authorization: Bearer $TK1688_API_KEY"
   失败时把 error 内容告诉用户。
3. 下载视频：优先用返回里的 content.url / video_url 直接下载；
   没有链接时用：
   curl -sL https://api.tk1688.com/v1/videos/<id>/content \
     -H "Authorization: Bearer $TK1688_API_KEY" -o ~/Download/tk-<id>.mp4
4. 告诉用户视频保存位置和文件名。

## 规则
- 生成按次/按秒扣费，提交前把模型、时长、尺寸告诉用户确认一次。
- prompt 尽量详细：主体、动作、镜头、光线、风格。用户给中文可直接用，模型支持中文时不翻译。
- 竖屏 size 用 720x1280，横屏 1280x720；2k 模型可放大一档。
