# Zorv 独立三方支付实施说明

## 工作区与适用范围

五个仓库均先成功 fetch origin，再从最新 origin/main 创建 person/wl/third_payment_1225 分支，位于 /Users/kuailegeziwl/goproject/.worktrees/third_payment_1225/ 下。原有工作区改动保留。任意已存在且获授权的 Android App 均使用独立支付，不按包名或策略记录是否存在限制。无配置、关闭或读取配置失败默认仅 IAP；不得回到旧支付列表。

- echat-core 基线：1c10bb8ec6431457d2beb2a45e3e75cc22cbb0f6
- echat-payment-service 基线：34ea858fd24338c6bd02d4995bc184b6fcafaaa7
- echat-admin-api 基线：acc4a2a7ff657915b9b6e1cb6a40458273fc124a
- echat-admin-web 基线：711d777870c390064709f7add03192abeb6e93f7
- echatApp 基线：a6a85ab1928441ae34d78ca4d9346e8f5fe41ecf

## 已确定规则

1. Google Play、FB 测试用户强制仅 IAP；Google 测试账号使用用户详情独立“Google 测试号”（is_google_test/admin_google_test_users），FB 使用“Facebook 测试号”；普通“测试用户”不是 Google 测试身份。
2. 投放用户或自然量累计成功充值严格超过 $15，才进入总开关与分群交集判断。UUID 直接取最后一个字符；累计金额/次数不含会员、续费、退款及测试交易，部分退款按整单排除。投放使用现有 DT/LY/TF/ZT campaign 合格单次归因证据，不从合并后的零散字段推断。
3. 三方完全脱离旧支付列表的权重、支付阶段、开关及自动保护。Continue 直达 PAYU；IAP 直达 Google。旧列表历史只读，不删除旧交易证据。
4. 充值仅对基础购买币加成；首购/通用赠币保持原规则，不参与加成。会员对官方会员赠币加成，不对天数加成。下单保存不可变权益快照。
5. 有效失败立即接续 Google；用户主动关闭或支付流程超时终止不自动接续，迟到失败也不接续。pending、单次轮询失败及生命周期本身不触发支付。原三方订单继续对账。
6. 官方接续保存关联购买组、来源订单与幂等身份；真实支付凭证保留，双付进入补偿，不假装未扣款。
7. 会员 Web 购买不自动续费，与 Google 订阅续费文案区分。会员 Web 成功依据服务端 paid+fulfilled，不要求不存在的 Play 收据；Google 仍保留原收据确认与 ACK 流程。

## 接口与后台

客户端接口前缀：/payment-api/v1/client/payments。

- POST /options：商品列表报价、资格、比例及权益；不会创建支付交易。
- POST /orders：增加 payment_preference 和 quote_id；请求身份绑定商品、支付偏好、报价。
- POST /initialize：原 order_id 契约，按快照直接初始化渠道。
- POST /:order_id/fallback：原订单所属用户鉴权、退出原因与幂等请求；返回 no_fallback、paid_awaiting_fulfillment 或 official。主动关闭/流程超时后用户手动点 IAP，使用显式 manual_official 关联接续，避免原首购预留阻断；不会清除原单的自动接续禁令。

后台页面 /payment/third-party-policy 跟随全局 App 选择。接口 /admin-api/v1/admin/third-party-payment-policies 提供 GET/PUT，附加 /preview。配置支持版本冲突检测、事务审计与用户命中预览。Google 测试身份仅由用户详情独立“Google 测试号”维护，无策略页重复编辑入口。

## 数据迁移与联调

core 新增独立策略、审计、Google 测试映射、报价、购买组及权益快照相关迁移，并注册到嵌入迁移执行器；权限种子采用幂等写入和软删除恢复。

本地根 go.work 仅关联本次新分支的 core、payment-service、admin-api；echat-pkg 使用仓库已声明的发布版本，不依赖原工作区。根 go.work 不作为服务部署配置提交。

独立部署时先发布 core 的对应版本，再在 payment-service、admin-api 中锁定该发布版本；不能使用旧 core 版本构建依赖新模型的服务，也不能把本地 go.work 联调成功等同于独立部署完成。本次不推送、合并、发布依赖或执行线上迁移。

## 发布前操作

- 确认 Zorv 官方支付与 PAYU 商户配置可用，在用户详情维护“Google 测试号”与“Facebook 测试号”。
- 执行新迁移与权限种子，先保持独立三方总开关关闭。
- 在授权测试环境完成真实查单、回调、履约、Google 接续和退款验收；本地模拟测试不代替真实支付验证。
- 双付人工退款由运营使用订单购买组及两笔原始交易核对，依提供商实际能力执行；本次不猜测或实现未经验证的三方自动退款协议。
- 关闭总开关只影响新交易，后台原单查单/履约继续运行。

## 验证记录

专用模拟器用于 Android UI 测试，不向用户真机安装测试 APK。真实 Google 初次订阅入口已接入原子权益发放，并验证同收据履约失败重试、精确订阅期限、退款后不可恢复及已完成回放幂等。

已完成的验证：

- core 全量 Go 测试通过；支付服务实际入口/退款/接续等关键边界修复后，完整 Go 模块测试通过。
- 管理 API 全量测试仅存在既有 TestHomeFeedResourcesFiltersAndSources（visual_home_feed_resources_test.go:60）失败；已在未修改的 origin/main 副本复现同一失败。排除这一条既有测试后，全量通过；本次相关测试均通过。
- 管理前端类型检查、完整 lint、生产构建和 Chromium 页面回归通过；覆盖基点/美分精度、版本冲突、测试账号排除、切 App/用户清理旧数据及窄屏。
- Android 完整支付门禁：664 个 core 单测、583 个 app 单测通过，devDebug 构建与 lint 通过；专用模拟器 UI 34/34 通过，未跳过。5 项隔离副本 mutation 均触发预期断言失败（1/2/3/2/2），真实工作区代码未被 mutation 修改。
- 模拟器首轮一项被 SystemUI 无响应弹窗抢走焦点；恢复后单项及全量 UI 均通过。一次归因 loopback 用例出现 10 秒网络超时；无代码/超时放宽，单项及完整门禁重跑通过。保留原失败和重跑日志，不以环境故障冒充功能断言失败。
- 当前环境没有隔离的本地 PostgreSQL 实例或测试 DSN；带 integration 标签的真实 PostgreSQL 约束/锁测试只能确认编译、运行时明确跳过，不能宣称已验证真实数据库并发。


最终验证日志位于工作区根 validation/，包括 Android 全门禁、UI、mutation、Go 全量结果、管理 API 已有 main 失败及排除此项后的结果。任务启动的专用模拟器已关闭；真机未安装测试 APK。

旧支付列表已全局弃用：菜单隐藏，历史只读，所有 App/平台禁止增删改；新支付不读取其权重、阶段、开关。历史真实交易继续查单，不删除账务事实。测试后台资源已发布验证；API/支付服务部署需单独验证，推送 test 不代表已上线。
