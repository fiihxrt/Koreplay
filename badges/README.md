# GDriplay 徽章包 / Badge Packs

文件名规格徽章（Fusion badges 格式）：正则匹配文件名，显示分辨率 / HDR / 编码 / 声道 / 播放平台等标签。

## 两套风格（壳子内置）

- **彩色**（GDriplay 自制，默认）：`xperience-engraved-color.json`，图片在 `engraved-color/`；透明底细描边彩字，平台走右上角官方 logo 角标（`platform-corner/`，官方图原色，腾讯/芒果黑字转白）
- **白色**（GDriplay 自制，第二选择）：`xperience-engraved-white.json`，图片在 `engraved-white/`；透明底细描边白字，平台角标白色版在 `platform-corner-white/`

旧 Xperience Prism / Aurora 已从壳子删除（本目录保留原包镜像与署名备查，不再内置）。

每套 49 个徽章、7 个分组（Resolution / Quality / Visual / Audio / Channels / Codec / Provider）。

直链：

- https://raw.githubusercontent.com/fiihxrt/Koreplay/main/badges/xperience-engraved-color.json
- https://raw.githubusercontent.com/fiihxrt/Koreplay/main/badges/xperience-engraved-white.json

## 播放平台 logo

国外 10 个（原包自带）：Netflix、Prime Video、Apple TV+、Disney+、HBO Max、Hulu、Peacock、Paramount+、Crave、Crunchyroll。

国内 5 个（自制补齐，照两套风格生成）：爱奇艺、腾讯视频、优酷、芒果TV、哔哩哔哩。识别正则参考 pppboom 规则的 stream 组简化而成，匹配中文名与常见英文/缩写写法（iQIYI、YOUKU、MGTV、bilibili 等）。

## 来源与署名

- 原包：Xperience Prism / Xperience Aurora，作者 Xperience，经 https://nuviobadges.com/ 索引。
- 原包地址：https://xperience-app.com/badges/7e2dd228-b40c-411a-8e7f-6706ff778f25.json （Prism）、https://xperience-app.com/badges/4e78abe1-5d0f-4486-b93e-d62cc0b3513c.json （Aurora）。
- 本仓库镜像了徽章图片并把 JSON 的 imageURL 改指本仓库，避免依赖原 CDN；国内 5 个平台徽章为本项目自制。平台名称与商标归各平台所有。

## 原盘风（自制，未内置）

- **原盘**（GDriplay 自制）：`gdriplay-disc.json`，图片在 `disc/`；白色无框官方标志式排版（4K ULTRA HD / ISO DISC IMAGE / H.265 HEVC / DOLBY DIGITAL PLUS / 2.0 CHANNELS），52 个徽章、8 个分组（Resolution / Source / Codec / Visual / Bit Depth / Audio / Channels / Provider），含 15 个平台图标（白色无框，厂牌角标未命中时文件名平台进规格排兜底）。在壳子「添加徽章包」粘贴直链导入看效果：

https://raw.githubusercontent.com/fiihxrt/Koreplay/main/badges/gdriplay-disc.json

## 官方（壳子内置备份）

- **官方·白色**（壳子内置备份，84 个：规格 52 + 字幕 10 + 语言 7 + 平台 15 白色带名角标，无 2.0）：`gdriplay-official.json`，规格图在 `official/`、平台图在 `official-white/`；直链 https://raw.githubusercontent.com/fiihxrt/Koreplay/main/badges/gdriplay-official.json
- **官方·彩色**（同上，平台 15 彩色带名角标）：`gdriplay-official-color.json`，平台图在 `official-color/`；直链 https://raw.githubusercontent.com/fiihxrt/Koreplay/main/badges/gdriplay-official-color.json
