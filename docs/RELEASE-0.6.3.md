# 0.6.3

伴侣自动配对与私网鉴权修复。

## 变更

- 修复 `isPrivateLan`：识别 IPv4-mapped IPv6（`::ffff:a.b.c.d`），避免同网 Mac 被误判为非私网而返回 401。
- 新增 `POST /api/companion/pair`：私网伴侣签发持久 `companionToken`；后续请求头 `X-TVWLED-Companion`。
- `/api/status` 增加 `supportsCompanionPair`、`companionProtocol`、`tvInstanceId`。
- 鉴权顺序：QR token → companion token → 私网免密 → 401。

## 升级说明

请安装本版 APK 后再使用 Mac 端「小米电视音量」0.10.1+ 的自动配对。旧版电视无法识别 `/api/companion/pair`，Mac 会提示升级电视端。
