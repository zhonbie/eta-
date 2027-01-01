---
name: pet-theme
description: 把用户提供的 GIF、PNG、WebP、逐帧目录、Aseprite 图集或 Clawd 主题转为白泽可导入的宠物包，校验后通过 present_file 发出 ZIP。用于制作宠物、转换宠物素材和检查宠物包。
---

# 制作白泽宠物

使用本技能的 scripts/pet_theme_convert.py 与 scripts/pet_pack_check.py 转换和校验用户提供的素材。工具改编自 dsh-Go，来源与许可见本技能的 LICENSE-AGPL-3.0.txt 和项目 THIRD_PARTY_NOTICES.md。

1. 确认用户想要的形象或取得用户提供的素材。支持 GIF、APNG、PNG、WebP、逐帧目录、Aseprite JSON 图集和 Clawd 主题。每个目录放同一种素材。
2. 检查 Python 是否能导入 Pillow 和 numpy，缺少时使用环境中可用的软件包安装方式安装这两项依赖。
3. 技能资源位于应用私有目录。若使用 Linux 环境，先通过 Android shell 把 scripts 下四个 Python 文件和素材复制到共享工作区，再从 Linux 的 /workspace 对应目录执行。保持四个脚本位于同一目录。
4. 转换用户素材。执行 `python3 <scripts>/pet_theme_convert.py --input <素材目录> --out <输出目录> --id <标识> --input-name <显示名称>`。可选 `--source <来源>`，像素风需要时加 `--crisp`。
5. 执行 `python3 <scripts>/pet_pack_check.py <输出目录>/<标识> --compat-reactions`。校验通过后打包 pack.json、生成的 PNG 及素材授权文件。文件应位于 ZIP 根目录或同一个顶层目录。
6. 用 present_file 将生成的 ZIP 作为文件卡片发给用户，并说明在设置中的宠物页选择导入。若 present_file 当前不可用，使用当前环境已有的文件分享工具并说明文件路径。

白泽同时支持旧版 name/fps/frames 序列帧包、dsh-Go schema 1 图集包和 Codex pet.json 本地图片包。图片使用透明底，避免裁掉脚底和伸展动作。

保留用户素材的作者、来源和许可。转换过程在本机进行。DSH Go 的小鲸鱼、鲸娘、小粉鱼需要单独素材授权，不随白泽发布。用户要求制作新形象时使用当前已配置的绘图能力，生成后再运行本技能的转换和校验。
