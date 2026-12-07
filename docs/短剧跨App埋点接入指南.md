# 短剧跨 App 埋点接入指南

版本：1.0  
更新日期：2026-12-07  
基准：echatApp `15d6252` 的短剧及公共统计实现。本文可作为其他 Android、iOS、Web App 的接入交接材料。

## 1. 适用范围与接入原则

覆盖短剧发现、Banner、历史、排行、全部列表、首页短剧入口、剧集播放、字幕/倍速、解锁、订阅和充值来源衔接。

- 业务代码提交本文的原始事件名；公共统计层负责平台分流、公共字段、账号归属、事件时间及去重。
- 产品行为使用 `PRODUCT`，只发数数 ThinkingData 和自有后台。
- 现金购买使用原公共支付漏斗和 `ALL` 范围；沿用原有渠道开关、订单确认及收入去重。
- 统计失败不得阻塞播放、权限、扣币、订单恢复、字幕切换或页面退出。
- 本文描述接入语义，不定义新的埋点 HTTP 接口。各 App 复用自己的统计 SDK/后台适配器，后台地址、认证、批次和响应按实际接收协议配置。
- 本文源码核对不代表其他 App 已接入，也不代表平台已收到事件。

### 1.1 平台分流

| 范围 | 允许接收的平台 | 例子 |
| --- | --- | --- |
| PRODUCT | ThinkingData、自有后台 | 短剧曝光、播放、解锁、页面与点击 |
| ALL | 按开关启用的 Firebase、AppsFlyer、ThinkingData、自有后台 | view_store、click_package、initiate_pay、purchase_success |

基准工程的平台适配器添加一次前缀：数数 `s_`、后台 `z_`、Firebase `f_`、AppsFlyer `a_`。例如业务调用 `short_drama_episode_play`，数数收到 `s_short_drama_episode_play`。跨 App 接入若共用同一报表，须保持此映射；不要业务层和 SDK 层各添加一次。范围判断使用显式平台标识，不根据事件名前缀猜测。

`ALL` 不表示绕过配置强制发往四端；例如基准正式配置关闭 Firebase Analytics。

## 2. 数据模型与公共参数

以下“必填”是跨 App 接入验收要求，按该事件适用条件填写；并不表示基准 helper 会自动验证所有字段。

### 2.1 公共统计层负责的字段

| 字段 | 类型 | 约定 |
| --- | --- | --- |
| event_id | string | 每条逻辑事件的唯一 ID；传输重试应保留原逻辑事件身份 |
| event_time | integer | 事件发生时间，Unix 毫秒；在提交统计队列时冻结 |
| session_id | string | App 公共统计会话，禁止替换为剧集或直播会话 |
| app_mode | string | 原公共入口提供的实际应用模式 |
| 用户身份 | 公共身份机制 | 冻结原账号；异步结果不能串到切换后的账号 |
| App/设备/版本/环境 | 公共身份或 SDK 配置 | 保持跨 App 可区分；不冒充短剧业务参数 |

### 2.2 页面、入口与内容字段

| 字段 | 类型 | 使用条件及含义 |
| --- | --- | --- |
| page_name | string | 页面事件必填，其他事件按上下文携带 |
| page_variant | string | 页面子形态；同 page_name 下区分首页/排行/全部 |
| source | string | 原内容 Tab：home、short、video、image、live；按实际可用入口填写 |
| entry_source | string | 具体内容入口，打开时冻结；支付 trigger 与此字段含义不同 |
| drama_id | string | 已知具体剧目时必填；真实服务端 ID |
| episode_id | string | 已定位剧集时填写；历史使用实际 last_episode_id |
| episode_index | integer | 服务端 episodeNumber，不能用数组下标替代 |
| module | string | banner、history、top10、all，按真实模块填写 |
| position | integer | 当前列表/轮播真实位置，从 1 开始，不因组件复用归零 |
| rank | integer | 真实排行榜名次，从 1 开始；非排行省略 |
| banner_id | string | Banner 真实广告 ID |
| play_session_id | string | 单次剧集观看的内存 UUID；与 session_id 独立 |
| request_id | string | 原业务幂等键 UTF-8 的 SHA-256，64 位小写十六进制 |

页面映射：

| 场景 | page_name | page_variant |
| --- | --- | --- |
| 短剧发现首页 | short | short_home |
| 排行页 | short | short_rank |
| 全部短剧 | short | short_all |
| 独立观看历史 | short_history | short_history |
| 完整播放器 | short_drama_player | short_drama_player |
| App 首页的短剧播放 | home | home |
| 订阅页 | subscription | 按公共订阅页真实形态 |
| 充值页 | purchase | 按公共充值页真实形态 |

`source` 示例：video → My → 短剧历史 → 播放，后续观看仍保留 `source=video`，不是 profile/purchase。若目标 App 没有这些 Tab，先建立与报表约定的真实映射，不能一律写 short。

常见入口为 `home_short_drama`、`short_banner`、`short_history`、`short_bottom_tab`。其余卡片入口从业务实际值透传，接入前与报表登记；不要把 entry_source 直接替换成当前 page_name。

### 2.3 结果与度量字段

| 字段 | 类型 | 约定 |
| --- | --- | --- |
| is_success / is_retry / has_more | boolean | 请求结果、是否显式重试、服务端分页信息 |
| page_no / item_count / total_loaded | integer | 实际请求页、该响应数量、合并后的累计数量 |
| stage / operation | string | 请求发生的阶段和动作，见第 5 节 |
| status / fail_reason | string | 受控结果枚举及原因；禁止原始异常文本 |
| price / balance | number | 门禁展示/点击的实际单集报价、实际余额，未知省略 |
| diamond_cost | integer | 原解锁操作的实际报价，不是现金金额 |
| price_source | string | 解锁结果使用 episode_quote |
| watch_duration_ms | integer | 实际播放累计毫秒，不是媒体 currentPosition |
| completed / is_started | boolean | 本次观看是否自然结束/实际开始 |
| end_reason | string | episode_switch、drama_switch、replay、exit |

布尔值在业务接口保持 boolean；基准公共适配层统一归一化为整数 1/0。数值保留数值类型，未知字段省略，真实零必须保留。禁止为了凑齐字段上传空 ID、伪造位置或金额。

## 3. 主事件目录

除现金事件外，本表全部使用 PRODUCT。

### 3.1 页面、曝光和点击

| 事件名 | 触发时机 | 关键业务参数 | 去重/注意事项 |
| --- | --- | --- | --- |
| page_view | 页面成为当前前台可见页面 | page_name、page_variant、source | 重组不报；真实返回/前台恢复可再次报；覆盖页不同时记底层 PV |
| tab_click | 用户点击底部 Tab | tab_name、previous_tab、is_reselect | 重选也报；程序性路由不冒充点击 |
| feature_click | 有效短剧入口/功能点击被接纳 | action、页面/来源；内容卡片含 drama_id、module、position | action=short_drama_open / short_history_open / short_drama_subscribe；内容未知不能伪造 |
| short_drama_card_expose | 单剧卡片满足曝光条件 | drama_id、页面、module、position；已知 episode_id/rank | 单剧 CTR 分母；同次页面访问/筛选/内容去重 |
| short_drama_banner_expose | 当前静止 Banner 图片就绪且满足曝光条件 | banner_id、drama_id、module=banner、position | 轮播的虚拟循环索引映射回真实广告位置 |
| short_drama_history_expose | 继续观看模块实际可见 | 页面、module=history | 模块曝光不能替代逐卡曝光 |
| short_drama_top10_expose | Top10 模块实际可见 | 页面、module=top10 | 同上 |
| short_drama_all_expose | 全部短剧模块实际可见 | 页面、module=all | 同上 |
| short_drama_section_click | 打开模块或展开排行榜 | module、action | 已有 action：open_history、open_top10、open_all、expand |
| short_drama_filter_click | 用户操作排序/标签筛选 | filter_type、filter_value、页面 | filter_type=sort/tag；排序为 hot/latest；标签为真实服务端值 |

曝光条件：前台活动状态（Android 为 RESUMED）且实际裁剪可见面积达到元素面积的 50%。预取、创建组件、列表成功返回都不算曝光。基准没有额外“停留 N 秒”的门槛，跨 App 不应自行增加后继续混用同一统计口径。

基准 Banner CTA 根据真实会员身份走打开短剧或订阅；分别使用 `action=short_drama_open` 和 `short_drama_subscribe`。目标 App 若产品路径不同，应上报真实接纳动作，不得照抄会员业务逻辑制造事件。

### 3.2 请求、播放与观看摘要

| 事件名 | 触发时机 | 关键业务参数 | 去重/注意事项 |
| --- | --- | --- | --- |
| short_drama_load_result | 真实请求完成并校验结果 | stage、operation、is_retry、is_success、原内容/来源；失败 fail_reason | 取消、旧账号、过期请求结果静默；不能用全部加载成功数代表播放次数 |
| short_drama_episode_play | 原生播放器真实进入播放状态 | drama_id、episode_id、episode_index、play_session_id、play_type | 每次观看一次；缓冲恢复/暂停恢复/URL 更新不重复 |
| short_drama_episode_complete | 原生自然片尾 | 同播放身份、watch_duration_ms | 每次观看一次；退出/跳集不算完成 |
| short_drama_playback_result | 当前原生视频失败 | 同观看身份、status=failed、stage=native、fail_reason | 基准原生失败当前使用 unavailable；不可上传播放器错误对象 |
| short_drama_view_end | 真正切集/切剧/重播/退出控制器 | 原观看上下文、play_session_id、watch_duration_ms、completed、is_started、end_reason | 基准仅对已实际开始的观看发一次；未播放就退出不产生摘要 |
| short_drama_auto_next | 自然片尾后接纳自动下一集 | 原观看上下文、from_episode_id、to_episode_id | 下一集仍需独立通过权限及实际播放边界 |
| short_drama_manual_next | 用户选择紧邻下一集 | from_episode_id、to_episode_id、selection_type=next | 选择不是播放成功 |
| short_drama_episode_select | 用户向前/跳集 | from_episode_id、to_episode_id、selection_type | previous / skip；无法确认顺序时 unknown |
| short_drama_subtitle_language_confirm | 用户确认实际可用字幕语言 | language、previous_language（已知时）、内容上下文 | 不报默认选择/自动恢复；无真实 Off 选项 |
| short_drama_playback_speed_confirm | 用户确认倍速 | speed、previous_speed、内容上下文 | 不报自动恢复或关闭面板 |

`play_type` 基准实际调用值：

- `full`：完整播放器播放。
- `home_entitled`：首页通过正式权限后的播放；它不是受限试看。

受限首页试看不混入上述完整剧集播放量；首页卡片曝光复用第 4 节 Feed。若其他 App 要增加专门的试看播放事件/值，应先作为独立扩展确认并划分报表，不能假设基准已有 `preview` 播放事件。

### 3.3 解锁与支付衔接

| 事件名 | 范围 | 触发时机与参数 |
| --- | --- | --- |
| short_drama_unlock_expose | PRODUCT | 真实单集付费门禁展示；内容/来源、price |
| short_drama_unlock_click | PRODUCT | 用户点击真实解锁 CTA；内容/来源、price、balance |
| short_drama_unlock_result | PRODUCT | 原业务解锁结果；drama_id、episode_id、request_id、diamond_cost、price_source=episode_quote、is_retry、status；失败 fail_reason |
| page_view / purchase_show | 公共既有规则 | 订阅实际展示；保留原短剧 trigger，不额外制造订阅成功 |
| view_store | ALL | 充值商店实际展示，短剧解锁 entry_source=short_drama_unlock |
| click_package | ALL | 原公共支付链路的套餐点击 |
| initiate_pay | ALL | 原公共支付链路发起支付 |
| purchase_success | ALL | 原公共支付链路确认成功；按原订单/收入事实去重 |

常见支付来源：VIP 门禁 `short_drama_vip`；首页受限试看订阅 `short_drama_preview`；短剧入口订阅 `short`；解锁充值 `short_drama_unlock`。入口按真实路径保留，不在所有短剧支付上统一硬编码同一个值。

支付事件参数与订单/金额/币种的确认时机必须继续遵守接入 App 的公共支付契约，本文不替代支付规范。不把扣金币、赠礼、解锁或支付返回页面记作 purchase_success。

## 4. 首页 Feed 的复用边界

基准 App 首页混合 Feed 中的短剧卡片复用公共 `feed_load_result`、`feed_item_expose`、`feed_ack_result`、`feed_retry`。

- 保留真实 batch_id、资源身份和批内位置；不能按发现页位置替代 Feed 索引。
- 只有前台且至少 50% 可见的实际支持项才能曝光/ACK；预加载不触发。
- ACK 成功须等服务端确认 accepted；业务 ACK 与产品曝光是不同事实。
- 不再对同一首页 Feed 卡片额外发 short_drama_card_expose 作为另一份曝光分母。
- 目标 App 没有同款 Feed 或 ACK 协议时，此部分标记不适用，单独确认其首页曝光契约，不伪造批次或发不存在的 ACK。

## 5. 请求结果、失败分类与原操作关联

### 5.1 load_result 阶段

| stage | 基准 operation | 说明 |
| --- | --- | --- |
| list | initial / refresh / load_more | 列表请求，含真实 page_no、module；成功含 item_count、total_loaded、has_more |
| banner | initial / refresh | 广告列表请求；真实成功数量 |
| detail | load | 详情获取成功，与 page_view 分开 |
| authorization | authorize / refresh | 正式播放首次授权及原授权续期结果 |
| media | resolve | 视频媒体地址解析/有效期校验 |
| subtitle | resolve / prepare | 字幕地址解析；基准 prepare 目前只有准备失败上报，不可据此计算完整准备成功率 |

失败只填实际已知参数，不用成功时才存在的 total_loaded/has_more 等伪造失败结果。

### 5.2 结果分类

`short_drama_unlock_result.status`：

- `success`：原解锁请求已明确成功。
- `rejected`：有可靠业务拒绝证据，如价格变化、变免费、余额不足、冲突、VIP/内容不可用。基准要求业务异常有可靠状态（无 HTTP 状态的明确业务结果，或排除 408/429 的 4xx），并匹配明确拒绝业务原因。
- `unknown`：超时、断网、408、429、5xx、未确认响应或其他不能证明拒绝的失败；即便附带类似余额不足的业务码，也不能冒充明确拒绝。

基准短剧 helper 可接受的受控原因集合：

```text
unknown, insufficient, unavailable, conflict, network, server,
unauthorized, forbidden, invalid_response, not_found, invalid_expiry,
expired, vip_required, price_changed, became_free, cancelled,
media_error, subtitle_error, storage, grant_denied,
episode_unavailable, retry, access_denied
```

这是参数白名单，不代表每个原因都有实际调用路径。取消与过期 owner 应优先静默，不因为列表中有 cancelled 就对所有取消发失败。目标平台错误码按可靠证据映射到此集合，无法确认使用 unknown。

### 5.3 幂等与重试

- request_id = SHA256(UTF8(原业务幂等键))，不重新生成一个与业务无关的随机请求号。
- 原解锁重试保留原请求身份和原报价；is_retry=true；价格变化后的新操作须遵守原业务重新确认规则。
- 基准解锁结果去重身份由 request_id + status + fail_reason 构成，可先报 unknown，确认后再报 success；报表按 request_id 看最终确认结果，不将所有状态行当不同解锁单数。
- 账号切换/控制器退出后丢弃旧回调，不能在新账号下补成失败/成功。
- 已确认支付成功不等于解锁成功，解锁成功也不等于播放器开始。

## 6. 观看会话与去重实现

建议每个账号下的播放器业务控制器持有独立观看状态，生命周期长于原生播放器实例。

1. 以剧集身份和显式重播代次管理 play_session_id。
2. 首次实际播放才发送 episode_play；暂停、缓冲、隐藏前结算播放区间。
3. 只累加实际 playing 状态的单调时间；避免使用系统日期时间差，避免将 seek 位置算成观看时长。
4. 自然片尾发送 episode_complete，标记 completed=true；不重复记观看摘要。
5. 切集、切剧、显式重播或关闭控制器时，若已开始且未总结，发送一次 view_end，并冻结原入口/原内容。
6. 下一次观看创建新 UUID。授权续期、地址更新、播放器重建、旋转不改变观看身份，不制造 view_end。

基准没有对未开始的观看发送 `is_started=false` 摘要。进程被系统直接杀死时也不能保证收到 view_end；不要通过补造自然完成来弥补。

曝光去重采用页面访问＋筛选条件＋实际内容身份；页面持有去重集合，不能让懒加载组件销毁后重新曝光。新页面访问允许新曝光。门禁曝光按当前页面内实际剧集去重；切集或价格状态变化不能错误沿用旧内容上下文。

## 7. 新接入与旧报表兼容

全新 App 优先实现主事件，不要求为了兼容历史报表再制造一套旧事件。已有旧报表的 App 迁移期间才保留以下事件，并添加 `analytics_role=compatibility`。

| 旧事件 | 新报表使用 |
| --- | --- |
| short_drama_tab_click | tab_click，tab_name=short |
| short_drama_page_expose | page_view + page_variant |
| short_drama_detail_expose | 页面进入用 page_view；详情成功用 load_result(stage=detail) |
| short_drama_banner_click | feature_click + module=banner |
| short_drama_history_click | feature_click + 真实历史入口上下文 |
| short_drama_top10_click | feature_click + module=top10 |
| short_drama_all_click | feature_click + module=all |
| short_drama_home_entry_click | feature_click + 首页来源上下文 |
| short_drama_subscription_open | 公共订阅 page_view / purchase_show，按 trigger 区分 |
| short_drama_coin_page_expose | view_store，entry_source=short_drama_unlock |

兼容事件和主事件绝不能相加计算 PV/点击/支付曝光。`short_drama_watch_summary` 仅在基准 helper 白名单保留，没有实际调用点；本指南不要求接入，观看摘要使用 `short_drama_view_end`。

## 8. 接入示例

示例为业务层原始事件对象；event_id/event_time/session_id/app_mode/用户身份由公共统计层补齐。ID 均为示意值，生产必须使用真实内容身份。

### 8.1 单剧曝光

```json
{
  "event": "short_drama_card_expose",
  "scope": "PRODUCT",
  "parameters": {
    "page_name": "short",
    "page_variant": "short_home",
    "source": "short",
    "entry_source": "short_bottom_tab",
    "module": "top10",
    "drama_id": "drama_demo_01",
    "position": 1,
    "rank": 1
  }
}
```

### 8.2 实际播放

```json
{
  "event": "short_drama_episode_play",
  "scope": "PRODUCT",
  "parameters": {
    "page_name": "short_drama_player",
    "page_variant": "short_drama_player",
    "source": "short",
    "entry_source": "short_history",
    "drama_id": "drama_demo_01",
    "episode_id": "episode_demo_03",
    "episode_index": 3,
    "play_session_id": "11111111-1111-4111-8111-111111111111",
    "play_type": "full"
  }
}
```

### 8.3 解锁结果未知

```json
{
  "event": "short_drama_unlock_result",
  "scope": "PRODUCT",
  "parameters": {
    "page_name": "short_drama_player",
    "page_variant": "short_drama_player",
    "source": "short",
    "entry_source": "short_history",
    "drama_id": "drama_demo_01",
    "episode_id": "episode_demo_03",
    "request_id": "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
    "diamond_cost": 20,
    "price_source": "episode_quote",
    "is_retry": false,
    "status": "unknown",
    "fail_reason": "network"
  }
}
```

该 request_id 为示例键的摘要，仅说明格式；生产必须从原业务键计算。确认原请求成功后，以相同 request_id 发送 success，不新增现金购买成功事件。

### 8.4 观看结束

```json
{
  "event": "short_drama_view_end",
  "scope": "PRODUCT",
  "parameters": {
    "page_name": "short_drama_player",
    "page_variant": "short_drama_player",
    "source": "short",
    "entry_source": "short_history",
    "drama_id": "drama_demo_01",
    "episode_id": "episode_demo_03",
    "episode_index": 3,
    "play_session_id": "11111111-1111-4111-8111-111111111111",
    "play_type": "full",
    "watch_duration_ms": 18500,
    "completed": false,
    "is_started": true,
    "end_reason": "exit"
  }
}
```

## 9. 接入顺序与平台适配

1. 复用/补齐公共 trackProduct 与 track 入口，显式携带 scope；冻结公共时间、会话和账号身份。
2. 建立页面/来源/入口映射和字段白名单，先接 page_view、tab_click、feature_click。
3. 实现真实可见区域曝光和页面级去重，再接列表/广告/详情的请求结果。
4. 在实际播放器回调接开始/自然完成/失败，增加独立观看身份及实际播放时长。
5. 在原解锁请求边界接结果，沿用原幂等键和错误分类，不改扣费逻辑。
6. 衔接公共订阅/充值入口，不另造支付成功。
7. 验证兼容事件是否确实需要，完成平台收数验收后再启用正式报表。

Android 使用原生播放器 playing/ended/error 回调及 RESUMED；iOS/Web 使用各自等价的实际播放、活动页面和可见性证据。不能只用“调用 play()”“ready”“媒体地址拿到”替代实际开始。

入队/平台传输的重试不应重新触发 UI 事件。适配器应独立处理单平台失败；如果无法保证端到端恰好一次，后台按事件身份去重并记录实际传输保障，不承诺零丢失。

## 10. 隐私与数据校验

- 仅接受已登记事件、字段、受控状态和原因；值限 string/boolean/有限数值，复杂对象不直接上传。
- 不上报媒体/字幕/支付 URL、Token、grant、Authorization、原幂等键、评论正文、原异常/响应。
- 不为串联播放而上传签名地址，使用内容 ID、play_session_id 和 request_id。
- 基准公共字段归一化限制参数名为字母开头、字母数字下划线且最多 40 字符，字符串最多 100 字符；跨 App 应保持接收端兼容，不能用长 JSON 字符串绕过白名单。
- 事件时间、用户、内容和入口在异步操作开始/原回调边界快照；晚到结果不读取新账号或新选集的身份。
- 统计不得发起正式授权、解锁、刷新 grant、ACK 或购买来“验证”事件成功。

## 11. 验收用例与报表口径

| 用例 | 应有结果 |
| --- | --- |
| 卡片可见 49% / 50%，App 后台 | 49% 不报；前台 50% 报一次；后台不报 |
| 列表预取、组件重组、卡片移出再移回 | 不因预取/重组上报；同访问内已曝光卡片不重复 |
| Banner 图片未就绪/正在滑动 | 不报 Banner 曝光；静止就绪且达到可见条件后才报 |
| 分页失败后重试、下拉刷新失败 | 保留真实页号与 operation；重试 is_retry=true；不伪造成功数据 |
| 进入独立历史后再播放 | 独立历史 PV；底层页不重复曝光；实际 last_episode_id 和原 source 保留 |
| 授权/解析成功但播放器未开始 | 有 load_result，无 episode_play |
| 暂停、缓冲、后台、seek、地址续期、旋转 | 不重复开始；非播放时段不计时；不因技术重建制造 view_end |
| 自然片尾→自动下一集 | 原集 complete 一次、auto_next 一次；下集真正开始才报其 play |
| 未开始就退出 / 实际播放后退出 | 前者无 view_end；后者一次摘要，completed=false |
| 显式重播 | 原观看总结，新 play_session_id；新一轮开始/完成可再次报 |
| 字幕默认/恢复与用户确认 | 默认/恢复不报，用户确认实际语言才报；倍速同理 |
| 解锁 408/429/5xx、断网 | unknown；不能仅凭业务码认定 rejected |
| 原解锁未知后重试成功 | request_id 不变，先 unknown 后 success；不重复算两笔解锁 |
| 充值成功后解锁失败 | purchase_success 按真实支付一次；unlock_result 独立失败/未知；无假播放 |
| 账号切换时旧请求晚到 | 不归属新账号，也不制造新账号失败 |
| 产品事件与现金事件分流 | 产品事件只到数数/后台；现金按平台开关投递 |
| SDK 不可用或统计队列失败 | 业务仍可播放、退出、解锁/恢复；无统计驱动的重扣费 |

推荐报表：

- 单剧卡片 CTR：同来源/模块/访问口径下，打开点击 ÷ 逐卡曝光；不要拿模块曝光作分母。
- 播放开始量：episode_play，按 play_type 区分；不要以 load_result 代替。
- 完播率：同观看批次的自然 complete ÷ 实际 play，以 play_session_id 关联；处理跨日窗口。
- 观看时长：view_end.watch_duration_ms；complete 的时长与摘要不能相加，说明进程终止造成的尾部缺失。
- 解锁成功率：按原 request_id 的最终确认状态统计，unknown 单列；不是所有事件行数相除。
- 收入：只复用公共 purchase_success 的已确认收入，不将 diamond_cost 当现金。

平台验收须分别留存测试 App/环境、测试账号标识、触发步骤、期望事件数、实际字段/平台到达情况和重复/隐私检查结果。代码测试、设备验证、平台收数是三个独立结论。

## 12. 基准来源与核对入口

本文正文不依赖以下文件才能理解。需追溯 Android 实现时，参考仓库相对路径：

| 来源 | 用途 |
| --- | --- |
| docs/短剧埋点实施说明.md | 原事件主口径、兼容迁移与历史验证记录 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/DramaAnalytics.kt | 事件/字段/原因白名单、PRODUCT、兼容标记 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/DramaExposure.kt | 50% 可见性与曝光去重 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/DramaDiscoveryController.kt | 列表请求结果、刷新分页与重试 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/ShortDramaDiscoveryScreen.kt | 页面、模块、筛选、卡片及历史事件 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/ShortDramaDiscoveryComponents.kt | Banner 曝光/点击及加载结果 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/ShortDramaPlaybackController.kt | 原授权/解析/解锁结果与观看退出 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/ShortDramaPlayerScreen.kt | 原生播放、自然结束、选集、字幕与倍速 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/DramaPlaybackEventSession.kt | 观看身份、累计播放时间和一次性摘要 |
| app/src/main/java/yumo/achat/app/ui/imagevideo/PageAnalytics.kt | 公共页面、订阅和充值曝光 |
| core/src/main/java/yumo/achat/core/analytics/EventTracker.kt | 公共接口、平台前缀、字段归一化 |
| app/src/main/java/yumo/achat/app/analytics/BusinessEventQueue.kt | 统计入队、公共身份冻结和去重 |

后续变更需同时更新事件字典、调用点、验收用例和本指南；新增平台/枚举、试看事件或业务含义变化须标明版本，不默默混入现有报表。
