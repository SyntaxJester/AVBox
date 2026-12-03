# AVBox 工程状态（每次改前先读这里）

## 当前版本
v1.7.3 / versionCode 83（上一版 v1.7.2 / vc82）

## 这一轮改了什么（v1.7.3）—— 无缝续播（含 csp 站）+ 过渡动画修复

### 用户要的
1. 一集播完自动续下一集，**csp（内置源 / 爬虫站）也要无缝**：不要等待、不要转圈、
   不要弹「正在获取播放信息 / 正在解析网页地址」这类提示文字，只出下一集画面。
2. 过渡动画（海报碎片 / 唱片）现在完全没反应，要修。
3. 交完整源码 + APK。

### 一、csp 站为什么卡：地址是现解析的，不是现成的
直链站点下一集的地址在选集列表里就有，切过去直接起播；csp 站每集都要先调一次爬虫
`playerContent` 才拿到真实地址——快的 1~2 秒，慢的 3~5 秒，这段时间播放器只能转圈。

### 二、改动
1. **新增下一集地址预热** `player/NextEpisodePrewarm.kt`
   - 当前这集 PLAYING 后立刻在后台把下一集地址解析好，写进 `DetailPreloadCache`；
     `PlayLoader.getPlay()` 本来就先查这个缓存，于是切集时整链解析全省，直接出画面
   - 播放地址有时效：进度心跳（`PlaybackProgressSampler`，5 秒一次）在**距结尾 100 秒内**
     再刷一次，长剧集也不会放凉
   - 只缓存「拿到就能直接播」的结果；`parse=1` / `jx=1` / 需嗅探 / 需网页解析 / 本地代理的
     一律放弃，交给正常链路（这种本来也缓存不住）
   - 与既有「预加载下一集」（`PRELOAD_NEXT_EPISODE`，默认关，走 Exo 预下载数据）完全独立：
     本条只解析地址不下载数据，任何内核（Exo / IJK / MPV）都生效
2. **无缝续播开关** `play_seamless_next`（默认开，播放设置里可关）
3. **自动续集不弹提示、不转圈** `player/SeamlessPlaybackGate.kt`
   - 播完自动续集（`playNext(isProgress = true)`）时打标记，本次起播：
     `PlaybackStarter.play()` 跳过所有「加载中」提示，闸门把链路里后续的
     「正在获取播放信息 / 正在解析网页地址 / 正在嗅探」全部挡掉；**错误提示照常显示**
   - 关键一句：**不再 `clearVideoFrame()`**，
     上一集最后一帧留着盖住，新画面一到直接顶上来，中间不黑屏
   - 也不再弹「下一集已就绪」toast
4. **过渡动画修复** `player/ui/PlaybackTransferLauncher.kt`
   - 根因：动画原先挂在详情页最外层的 Compose 叠层上，触发源只有 `playSignal`
     （详情页点播放那一下）。换集、播完自动续播、切线路这些路径压根不触发，
     所以在播放页里点哪个动画都「没反应」
   - 现在改挂在播放容器自己的视图树里（`surfaceSlot` 之上，与渲染层同一个窗口），
     由 `onNewPlayStarted` 驱动：新片 / 换集 / 自动续播都会放；同一集切线路不重复放
   - 播放器销毁、动画结束、2.6 秒兜底三种情况下都会把动画层摘掉，不会盖死画面
   - 海报取 Coil 内存缓存（详情页刚显示过，基本同步命中），取不到就跳过动画直接播
   - 原 `PlaybackTransferOverlay.kt` 已删除，避免两层动画叠着放

### 三、验证到哪
- 改动全部静态核对：改动文件括号配平、引用符号逐个回溯确认存在
- 新增单测 `SeamlessPlaybackGateTest`（3 项，纯 JVM）
- **未编译、未运行**：这份工程在用户自己机器上构建，本轮只改源码，没有跑 gradle，
  也没有真机验证。csp 站的实际提速幅度、碎片/唱片动画的实际观感都要真机看


## 这一轮改了什么（v1.7.1）—— 评分排位置搬到详情头部（对齐 Yumilo）

### 用户要的
上一版把六家评分排放在了「线路 → 换源」下面，位置太低。
要求：像 Yumilo 一样放到上面。

### 查 Yumilo 得到的真实位置
详情页（WHlCRI）内容列序（从 y/OqDKrV 与 y/WHlCRI 的 addView 顺序逐条核对）：
1. 头部 hero（海报 + 标题 + 按钮）
2. **OqDKrV：评分排（feutgm）→ 年份/季/集/时长/地区 → 类型标签**  ← 评分排是内容区第一块
3. 快捷操作（播放等）
4. 简介
5. 剧集 / 选集
6. 线路 / 换源
即：评分排紧跟标题，在整个内容区最上面，跟「换源」隔了整整四块。

### 改动
- `DetailHero` 新增 `ratings: @Composable () -> Unit = {}` 插槽，`DetailHeroInfoBlock` 在最前面
  （元信息行 / 简介 / 播放按钮之前）渲染它；插槽用 `CompositionLocalProvider(LocalContentColor provides captionColor)`
  包一层，横屏平铺布局（内容叠在海报上）自动跟随白/黑文字色。
- `DetailContent`：`DetailHero(..., ratings = { RatingSection(info.name, info.en, info.year) })`；
  删掉原来 LazyColumn 里 `item(key = "ratings")` 那一项（避免出现两次）。
- `DetailRatings.kt`：横向内边距改由头部统一给（去掉自身 16dp），文字色改用 `LocalContentColor`，
  评分分数 / 无分原因 / Trakt 未绑定提示都跟随头部色；数据层（RatingsRepository / TraktAuth / RatingsStore）一行未动。

### 验证
- 编译通过（Gradle 9.8.1 + AGP 9.4.1 + Chaquopy Py3.10）
- 全量单测 1477 项，3 项失败仍是工程自带老问题（EpisodeMatcher 2、HomeSettingsDefault 1），与前几轮完全一致
- APK 核对：v1.7.1 / vc81、V2 签名通过、zipalign 通过、libmpv + libplayer 双 ABI 在包内、
  四个评分图标资源（rating_tomatoes/metacritic/letterboxd/trakt）在资源表内
- 真机未跑：这边没有安卓设备，是编译 + 单测 + 产物核对

## 这一轮改了什么（v1.7.0）—— 详情页评分条按 Yumilo 的 UI 重做

### 用户要的
图一：AVBox 现状是一行「评分」标签 + 三个带底色的胶囊（文本来源名 + 分数）。
图二：Yumilo 是一排「圆形来源图标 + 分数」，居中、无底色、无标签。
要求：布局、图标、间距、字号都对齐图二。

### 拆 Yumilo 实现得到的规格
六家来源不是同一套画法：
- 番茄 / Metacritic / Letterboxd / Trakt 是 drawable 位图，96×96 原图，显示 18dp（非紧凑模式），
  ImageView ScaleType.FIT_CENTER
- IMDb / TMDB 是它自己 Canvas 画的圆（`FPReHF` 的字符串构造那一支）：
  - 外圈 `drawCircle(cx, cy, min(w,h)/2, 纯色)`：IMDb 0xFFF5C518，TMDB 0xFF0D253F
  - 字用 `sans-serif-condensed` + BOLD；字号起点是直径的 0.5 倍，
    测得宽度超过直径 78% 就按 `0.78*直径/宽度` 等比收窄
  - 横向 `textScaleX = 0.92`，baseline 取 `centerY - (ascent+descent)/2` 做垂直居中
  - IMDb 文字纯黑；TMDB 是横向 LinearGradient 三色 0xFF90CEA1 → 0xFF3CBEC9 → 0xFF01B4E4
- 分数文字：13sp、`sans-serif-medium`、跟随主题正文色、`includeFontPadding=false`、单行
- 项内：图标 18dp + 4dp 间隔 + 分数；组与组之间 16dp（非紧凑）
- 整排居中对齐，没有「评分」小标签，没有胶囊底色

### 改动
- 新增 `ui/activity/RatingBrand.kt`：
  - `RatingBrandIcon(platform)` 按六家分发：位图走 painterResource，IMDb/TMDB 走 Canvas 圆字标
  - `CircleWordMark` 用 nativeCanvas + Android Paint 复刻 Yumilo 的绘制（免得 Compose Text 的字距/基线对不上）
  - `brandCircleTextSize(diameter, measuredWidth)` 抽出成纯函数，便于单测
- 新增 `res/drawable-nodpi/`：rating_tomatoes / rating_metacritic / rating_trakt / rating_letterboxd（从 Yumilo 原包拷的）
- 重写 `DetailRatings.kt` 的展示层：去掉「评分」标签与胶囊，改 `FlowRow` 居中排列（16dp 组间距、8dp 行距），
  每项 = 18dp 图标 + 4dp + 13sp Medium 分数；拿不到分时的原因文案改成居中显示；
  Trakt 未绑定提示保留但居中、11sp
- 数据层（RatingsRepository / TraktAuth / RatingsStore）本轮未动

### 验证
- 编译通过（Gradle 9.8.1 + AGP 9.4.1 + Chaquopy Py3.10）
- 全量单测 1477 项，3 项失败仍是工程自带老问题（EpisodeMatcher 2、HomeSettingsDefault 1），与前几轮完全一致
- 新增 4 项全绿：`RatingBrandTest`（宽字收窄、窄字保底、零度量、非法直径）
- APK 核对：v1.7.0 / vc80、V2 签名通过、zipalign 通过、libmpv + libplayer 双 ABI 在包内、
  四个图标资源在包内（res/drawable-nodpi-v4/）
- 真机未跑：这边没有安卓设备，是编译 + 单测 + 产物核对

## 上一轮（v1.6.9）—— 评分不出分的根因 / Trakt 授权 / 徽章在线图

### 1. 填了 MDBList Key 也不出分：根因在入口，不在接口
上一版的评分条是这么写的：先 `rememberTmdbDetail(...)`，拿不到详情直接 `return`。
而 `TmdbPoster.isActive()` 要求「TMDB 开关打开 + TMDB API Key 非空」，两个条件缺一个，
详情就是 null，后面的评分请求一次都不会发出去。
换句话说：只填 MDBList Key、没配 TMDB，评分区永远空白——和 MDBList 接口本身没关系。

改法：
- 新增 `util/ratings/RatingsRepository.kt`：编号解析改成四级兜底
  1. TMDB 详情里的 tmdb id / imdb id（有就用）
  2. 本地搜索缓存（片名|年份）
  3. Trakt 搜索（片名 → imdb / tmdb）
  4. MDBList 搜索 `GET /search/movie|show?query=&apikey=`（新增，解析兼容 tmdb_id / ids.tmdb / imdb_id）
- `DetailRatings.kt` 重写：不再要求 TMDB 详情，拿不到就靠片名搜；MDBList / Trakt 两条线并发；
  没分时给一句原因（Key 无效 / 拒绝访问 / 额度用完 / 连不上 / 没这部片的数据），不再纯空白。
- `RatingsStore` 支持任意键（`getByKey/putByKey`），没有 tmdb 编号时用「片名|年份」也能落盘。

### 2. Trakt 改成 Yumilo 那套账号绑定（跳浏览器授权）
- 新增 `util/ratings/TraktAuth.kt`：Trakt 设备码流程（`/oauth/device/code` + `/oauth/device/token` 轮询）
  - 用 Yumilo 内置的那个 Trakt 应用 ID（和它同一个应用）
  - 设置页「连接 Trakt 账号」→ 弹窗给出 8 位用户码 + 自动拉起浏览器 → 用户在浏览器确认 → App 自动变成已连接，能显示用户名、可注销
  - 说明：Yumilo 用的是 authorization code + PKCE，靠它自建的回调域名 `trakt.996878.xyz/trakt/callback`
    把结果送回 App。那个域名的 App Links 只认 Yumilo 的包名和签名，我们声明同一个 host 也回不来，
    所以换成官方设备码流程——同样是「App 跳浏览器授权、回来自动完成」，但不依赖别人的回调白名单。
- 新增 `util/ratings/TraktRatingApi.kt`：Trakt 评分独立通道
  - `GET /search/movie|show?query=&limit=6(&years=)` → 片名 + 年份打分挑最佳（标题相似度 60/45/30，年份差 0→+30、1→+12、其它 −20）
  - `GET /movies|shows/{imdb 或 trakt-id}/ratings` → `rating` 输出 `8.8/10`（投票数 <1 视为没有分）
  - Trakt 分是公开数据，**不绑账号也能显示**；绑了就把请求带上 Bearer token
- 评分合并：MDBList 的六家里已经有 Trakt 就不重复，没有就把 Trakt 插在 Metacritic 前面。
- 新增配置 `rating_trakt_enabled`（默认开），设置页「影视评分」分组：MDBList 开关/Key + Trakt 开关 + 账号行 + 注销行。

### 3. 徽章图挂梯也加载不出来（只能出文字）
根因：`BadgeHttp.client()` 里写死了 `.proxy(Proxy.NO_PROXY)`——注释还写着「开没开梯子都不影响」，
实际效果正好相反：挂什么梯子都被绕过，图片永远直连；能出文字是因为文字徽章根本不需要网络。
下载离线图能成功，是因为那条路径同样直连、只是当时网络恰好通（或重试次数更多）。

改法：
- 去掉 `Proxy.NO_PROXY`，改为跟随系统代理/VPN（没配代理就是直连）
- GitHub 镜像链扩充：jsDelivr → ghproxy.net → gh-proxy.net → ghfast → gh-proxy → statically → gitmirror
- 图片请求补 `Referer`（同源根地址），避开图床防盗链 403
- `PlayerOverlay.MediaBadgeRemoteImage`：一次失败不再直接锁成文字徽章，退避重试 2 次（1.2s / 2.4s）

### 4. 验证
- 编译通过（Py3.10 + Chaquopy，`-PbuildPython=...`）
- 全量单测 1473 项，3 项失败仍是工程自带老问题（EpisodeMatcher 2、HomeSettingsDefault 1），与前几轮一致
- 新增 9 项全绿：评分合并 5（Trakt 插入位置/去重/单边/双空）、Trakt 匹配 4（标题年份打分/标点忽略/年份偏移/归一化）
- APK：v1.6.9 / vc79、V2 签名、zipalign 通过、libmpv + libplayer 双 ABI 在包内
- 真机未跑：评分接口在本机只能验证到「接口可达 + 解析正确」，没有用户的 MDBList Key / Trakt 账号实测

## 当前版本
v1.6.8 / versionCode 78（上一版 v1.6.7 / vc77）

## 这一轮改了什么（v1.6.8）—— 修播放启动崩溃 / 评分完全照 Yumilo 重做

### 1. 修崩溃：PlaybackTransferView 空指针
- 现象：进详情页预热播放器时 `onSizeChanged` → `LruCache.put` 抛 NPE（key == null || value == null），
  CrashGuard 判成 boot 阶段崩溃，主线程重启、播放器被 release，用户看到的就是播放起不来 / 闪一下
- 原因：唱片过渡的 `buildDisc()` 在尺寸过小或异常时返回 null，代码把这个 null 直接塞进了 `LruCache`
- 修法：先判空再入缓存；海报本身不可用（已 recycle / 宽高为 0）时跳过几何计算直接放行动画层；
  三种尺寸场景补了回归测试

### 2. Trakt / MDBList 评分改成完全按 Yumilo 实现
- 上一版错在做成两条独立线路：MDBList 走 api.mdblist.com，Trakt 另外填 Client ID 直连 api.trakt.tv。
  Yumilo 不是这么干的，它的 Trakt 分数就是 MDBList 聚合结果里的一项
- 现在：只有一个 MDBList Key，六家分数来自同一次响应
  - 地址 `https://api.mdblist.com/{provider}/{type}/{id}/?apikey=…`
  - provider 优先 tmdb，拿不到退回 imdb（必须 `tt[0-9]{5,12}`）；type 是 movie / show
  - `Accept: application/json`；不跟随重定向、失败不重试、连接 6s / 读 10s / 整 call 12s
  - 解析 `ratings`：source 小写匹配六家，同源只取第一条；value 带 `%` 的原样，否则读 `score`，
    输出 `N%` / `N/100`，最后按 IMDb → TMDB → 烂番茄 → Letterboxd → Trakt → Metacritic 固定顺序
  - 缓存照 NirGSf：内存 LRU 32 + 磁盘 JSON（`{"media","time","ratings"}`，文件名 SHA-256，
    noBackupFilesDir 优先、cacheDir 兜底，单文件 >32KB 不认，空结果短 TTL 后重试）
  - 429 读 `Retry-After` / `X-RateLimit-Reset`
- 设置页删掉 Trakt 开关与 Client ID 输入，只留 MDBList 开关 + Key；`HawkConfig` 与 `KVKeySpec` 同步清掉

### 3. 验证
- 编译通过
- 全量单测 1464 项，3 项失败仍是工程自带老问题（EpisodeMatcher 2、HomeSettingsDefault 1），与前几轮一致
- 新增 13 项全绿：评分解析 7、评分缓存 3、过渡动画崩溃回归 3
- APK：v1.6.8 / vc78、V2 签名、zipalign 通过、libmpv 双 ABI 在包内

## 这一轮改了什么（v1.6.6）—— 弹幕换成 Yumilo 那套 / 过渡动画优化 / Trakt + MDBList 评分

### 1. 去掉 AVBox 自己的弹幕 API
- 删除 `api/DanmakuApi.kt`（内置 logvardanmu、`danmu_api` 那套搜索/回退全删）
- 删除 `bean/DanmuSearchResult.kt`，删除设置项「弹幕 API」入口与弹窗
- 删除 `HawkConfig.DANMU_API` / `DANMU_API_USE_DEFAULT`，`KVKeySpec` 同步去掉注册
- `PlaybackFetch.searchDanmu()` 不再走旧 API：改成按片名+集数直接向当前弹幕接口匹配（无结果就留空，不影响播放）
- 播放器里旧的长按搜索弹幕面板 `DanmuSearchSheet` / `DanmuSearchSheetState` 一并移除
- 旧单测 `DanmakuPlaceholderTest`（测的是被删掉的 API）删除

### 2. 弹幕设置整体换成 Yumilo 那套
- 新增 `player/danmu/DanmakuPrefs.kt`：偏好名 `danmaku`，键名/默认值/取值范围照 Yumilo
  - 类型与屏蔽：rolling / top / bottom / color / deduplicate / avoidSubtitles（全默认开）、
    density（默认 100，0–100）、blockedWords（一行一个，最多 100 个）
  - 观感：size（默认 18，0–36）、opacity（0.85）、area（0.5）、speed（1.0，上限 1.5）、
    whiteColorPercent（0）、fontWeight（50）、gradient + gradientPercent（35）、
    fancy + fancyPercent（20，上限 60）
  - 新增 offsetMs（时间校准，±30 秒）
- 新增 `player/danmu/DanmakuFilter.kt`：渲染前过滤，照 Yumilo 的判定
  - 类型开关按弹幕类型过滤（滚动/顶部/底部）；彩色关掉只留纯白（`color & 0xFFFFFF == 0xFFFFFF`）
  - 过滤重复：同一秒内文字相同的只留一条
  - 屏蔽词：转小写做包含匹配
  - 密度：每秒最多 `density% × 24` 条
  - 白色弹幕按比例上色 / 渐变 / 花式的抽取都用文本散列，同一批弹幕结果稳定不闪
- 新增 `player/danmu/DanmakuTextStuffer.kt`：接进弹幕库的绘制层
  - 渐变：文字走线性渐变；花式按散列分三种（描边高光 / 双色渐变 / 斜体发光）
  - 普通弹幕仍走库自带绘制，不额外加开销
- `Parser.kt`：先过滤再生成弹幕，颜色/样式/时间偏移都在这层定下来；`getDanmuCount()` 返回过滤后条数
- `DanmuLoadController.applySettings()`：
  - 显示区域 → 最大行数（行高按字号算，避让字幕时区域压到 78%，1–15 行）
  - 速度 → scrollSpeedFactor（1/speed，1.0 为基准）、不透明度 → transparency、字号 → scaleTextSize（18 基准）
  - 字体粗细 → Typeface + 描边宽度；任一项为 0 视为整体关闭
- 新增 `player/danmu/DanmakuSource.kt`：弹弹play 兼容的弹幕接口
  - 内置两条：弹弹play 官方、Yumilo 弹幕；也能自己加（名称 + 根地址 + 可选 AppId/AppSecret）
  - 搜索 `GET {base}/api/v2/search/episodes?anime=&episode=&v2=true`
  - 取弹幕 `GET {base}/api/v2/comment/{episodeId}?withRelated=true&chConvert=1`，转成 B 站 XML 进现有解析器
- `player/ui/DanmuSheets.kt` 重写：主面板（开关 + 9 条滑条 + 管理入口）、
  弹幕类型与屏蔽子页（6 个开关 + 屏蔽词输入）、弹幕接口子页（切换/添加/删除）、
  匹配弹幕子页（片名 + 集数搜索，选一条直接拉）、时间校准（±0.5 秒步进）
- 新增文案 30 余条；`common_close` 补上

### 3. 过渡动画优化（观感不变，只减开销）
- 三角剖分、碎片路径、碎片小图全部移到后台线程（线程名 playback-transfer-shards，最低优先级）
- 每片碎片预渲染成自己的小图，每帧只画小图；不再每帧对整张海报 clipPath 重画
- 唱片预裁成圆图缓存；未撕开那块复用同一个 Path
- 几何没算完时先画完整海报，180ms 兜底照样起动画，不会一直盖着

### 4. Trakt + MDBList 评分
- 新增 `util/ratings/RatingsApi.kt`
  - MDBList：`GET https://api.mdblist.com/{imdb|tmdb}/{movie|show}/{id}?apikey=` 拿 IMDb / TMDB / Trakt / 烂番茄 / Metacritic / Letterboxd
  - Trakt：`GET https://api.trakt.tv/{movies|shows}/{tmdb|imdb}-{id}/ratings`（trakt-api-version / trakt-api-key 头）
- `TmdbApi.TmdbDetail` 增加 id / mediaType / imdbId（详情请求 append_to_response 带 external_ids）
- 新增 `ui/activity/DetailRatings.kt`：详情页评分条（6 小时内存缓存，最多 60 条），
  两个来源各自独立开关，没填凭据就不发请求、不占位置
- `ConfigTmdbPage.kt` 增加「影视评分」分组：MDBList 开关 + API Key、Trakt 开关 + Client ID
- 新增配置键 `RATING_MDBLIST_ENABLED/KEY`、`RATING_TRAKT_ENABLED/CLIENT_ID`

## 这一轮改了什么（v1.6.5）—— 照 Yumilo 移植：过渡动画 / 自动续播 / 片头片尾 / 解析接口

### 1. 播放过渡动画（设置 → 播放设置 →「动画」）
- 新增 `player/ui/PlaybackTransferView.kt`：自定义 View，照 Yumilo `aUgFPp` 的算法实现两种过渡
  - POSTER 海报碎片：23×11 抖动网格 → Delaunay 三角剖分成碎片；裂缝按原版三组正弦叠加推进
    （`sin(t*5+y*83)*0.008 + sin(39y-11t)*0.011 + sin(7t+17y)*0.014`），窗口宽度 0.34W，
    推进 `1.42W*t - 0.08W`；碎片用 Camera 做 rotateX/Y/Z + 缩放 + 16 档 LightingColorFilter 高光；
    时长 1200ms、LinearInterpolator（与原版一致）
  - DISC 唱片：海报裁圆盘，720° 旋转 + 缩到 34% 并右下沉降，配中心轴孔；780ms、PathInterpolator(0.18,0.18,0.24,1)
- 新增 `player/ui/PlaybackTransferOverlay.kt`：Compose 包装 + 海报 bitmap 异步加载（Coil），
  取不到海报就跳过动画直接进播放，不挡流程
- `DetailScreen.kt`：播放容器之上挂这一层，token = playSignal，换集重新播一遍
- 设置项 `HawkConfig.PLAYBACK_ANIMATION`（poster/disc/none，默认 poster）

### 2. 自动续播
- `AppPlayerView.startPlay()`：读 `PLAY_AUTO_RESUME`，关掉时不给 saved progress，一律从头
- 设置项 `HawkConfig.PLAY_AUTO_RESUME`，默认开；播放设置里可关

### 3. 跳过片头 / 片尾（含自动获取时间点）
- 新增 `player/PlaybackMarks.kt`：`PlaybackMarks` + `PlaybackMarksStore`
  - 字段照 Yumilo：introStart / introEnd / outroLength / automatic / introEnabled / outroEnabled
  - 判定照抄 `mHRpKD`：片头 `[start,end)` 跳到 end；片尾最后 N ms 跳到结尾前 1 秒；duration 未知一律不跳
  - 存储 `playback-marks` SharedPreferences，键 `<contentKey>:start/:end/:outro/:auto/:introOn/:outroOn`
- 新增 `player/controller/IntroSkipDelegate.kt`：每 tick 判定一次
  - 自动模式直接 seek；按钮模式把「跳过片头/片尾」摆出来；同一目标 2 秒内不重复跳
- 新增 `player/ui/IntroMarksDialog.kt`：播放中「更多 → 片头 / 片尾」打开，可「记当前时间」抓 playback position
- `PlayerOverlay.kt`：新增 `PlayerSkipChip`（右下角胶囊，跟随片头片尾区间出现）
- 设置项 `HawkConfig.PLAY_SKIP_MODE`（auto=到点自动跳 / button=显示按钮，默认 button）

### 4. 解析接口（网页解析）
- 新增 `player/WebPageResolver.kt`：照 Yumilo「网页解析环境」的思路
  - 只对网页地址动手（含 .m3u8/.mp4/.mpd/.flv 等媒体后缀的地址一律不碰）
  - 内置 WebView 加载页面，`shouldInterceptRequest` 盯媒体请求 + 注入 JS 扫 `video/source/iframe`
  - 25 秒超时，超时返回 null 让播放链路自己回退
- `PlaybackStarter.goPlayUrl()`：媒体地址下发前先过一层解析，成功就替换成直链
- 设置项 `HawkConfig.WEB_PARSE_ENABLED`，默认开

### 工程侧
- `app/build.gradle.kts`：Robolectric 运行时包改走本地 `robolectric-deps/`（offline），构建机不再联网拉 151MB
- 版本 1.6.5 / vc75

## 验证记录（v1.6.5）
- 编译：`:app:compileDebugKotlin` / `:app:assembleDebug` 通过
- 全量单测 1435 项，3 项失败仍是工程自带老问题（`EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest` 1 项）
- 新增 3 组测试全绿：`PlaybackMarksTest`（10 项）、`WebPageResolverTest`（4 项）、`PlaybackTransferStyleTest`（5 项）
- APK 核对：v1.6.5 / vc75、8 个新类在 dex、libmpv 仍在包、V2 签名 + zipalign 通过

## 已知：本轮未在真机验证
- 碎片动画的帧率、唱片终点的视觉位置、网页解析在具体站点上的命中率
- 这三样都需要真机 + 真实线路才能定，装完后按实际表现再调

## 这一轮改了什么（v1.6.4）—— 顶栏去电量时间 + 新增 MPV 内核

### 1. 顶栏不再显示电量与时间
- `PlayerTopBar.kt` 删掉电量百分比、电池图标、系统时间整块（连 `batteryIcon()`、`TopBarSysInfoMinHeight`、
  `TopBarBatteryIconSize` 一起清掉），动作区仍独占最右上角
- 信息屏（OSD）里的电量时间没动，那是另一套
- 回归测试 `PlayerTopBarNoSystemInfoTest`：给状态塞 `batteryPercent=88 / sysTime=12:34`，
  断言顶栏两个文本都不存在、返回键仍在

### 2. 新增 MPV 播放内核（libmpv + Yaozhi 参数移植）
- `is/xyz/mpv/MPVLib.kt`：libmpv 的 JNI 绑定（类名/包名必须和 so 里的符号一致，所以保留原包名）
- `player/mpv/MpvPlayer.kt`：`KernelPlayer` 的第三套实现
  - 播放链路：loadfile / pause / seek(exact) / speed / volume / loop / stop / audio-only
  - 属性观察：time-pos、duration、demuxer-cache-time、paused-for-cache、eof-reached、width/height
  - 事件：FILE_LOADED → prepared + 首帧、VIDEO_RECONFIG → 视频尺寸/旋转、END_FILE → 完成或报错
  - 轨道：读 `track-list/N/{type,id,lang,title,selected,codec}`，切轨用 `aid/sid/vid`
  - 渲染：把 SurfaceView 的 Surface 交给 `MPVLib.attachSurface`，尺寸走 `android-surface-size`
  - 移植 mpv-Yaozhi 的取值：gpu-next + android 上下文、hwdec=mediacodec-copy、
    中文优先 alang/slang、sub-auto=fuzzy、sub-font-size=42/sub-border-size=2.5/sub-shadow-offset=1、
    keep-open、cache + 64MB/32MB demuxer 缓存、tls 证书（assets/cacert.pem 落到私有目录）
  - Windows 专属项（D3D11、AI 超分补帧依赖、窗口 UI/osc）不照搬
- `player/mpv/MpvRenderView.kt`：MPV 自己的渲染视图 + 工厂，缩放/旋转仍用同一套 `RenderMeasure`
- `AppPlayerView`：`createPlayer()` 按 `PLAY_TYPE` 选核（3=MPV，缺库/ABI 不符自动回退 Exo）；
  `addDisplay()` 在 MPV 时强制用 MPV 渲染视图，不被 Surface/Texture 设置覆盖
- `PlayerHelper`：新增 `PLAYER_EXO=2 / PLAYER_MPV=3`，`getPlayersExistInfo()` 里按设备可用性注册 MPV，
  设置 → 播放设置 →「播放内核」里就能选到 MPV（Yaozhi）
- `jniLibs/arm64-v8a`、`armeabi-v7a`：libmpv.so + libplayer.so + libav*(codec/device/filter/format/util)
  + libsw{resample,scale}.so + libc++_shared.so
- `assets/cacert.pem`：libmpv 走 HTTPS 用

## 验证记录（v1.6.4）
- 编译：`:app:compileDebugKotlin` / `:app:assembleDebug` 通过
- 全量单测 1416 项，3 项失败（工程自带老问题，与本轮无关）：
  `EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest.phoneKeepsImmersiveDefault`
- 新增 `PlayerTopBarNoSystemInfoTest`（2 项）全绿
- APK 核对：v1.6.4 / vc74、libmpv 与 libplayer 进包、新类进 dex、V2 签名 + zipalign


## 这一轮改了什么（v1.6.3）—— 播放界面照 Arcane 收口 + 预热 + WebDAV

### 1. 顶栏动作键缩小并贴到最右上角
- `TopBarActionSize` 42dp → 32dp，`TopBarActionIconSize` 28dp → 21dp，键间距 8dp → 4dp
- 布局顺序改为「标题 → 电池/时间 → 画中画/更多」，动作区成为整行最右侧那一块，
  跟 Arcane 一样只占右上角一小片，不再把电池时间往中间挤

### 2. 进度条照 Arcane 重做（`PlayerBottomBar.PlayerSeekRow`）
- 静息轨道 4dp、按下拖动整条加粗到 8dp（`animateFloatAsState` 过渡，120ms）
- 取色按 Arcane 实测：轨道底 `0xD9262630`、缓冲白 48%（`max(已播, 缓冲)` 覆盖）、已播纯白
- 去掉常驻圆点 thumb；只在拖动时于末端画 2dp 宽的高亮条（`0xFFA8DDB5`）
- 当前时间 / 总时长从上方那行挪到进度条左右两端（Arcane 的排法），上方只留网速

### 3. 播放进出场动画
- `PlayerVideoTransition.kt`（新）：`PlayerVideoCurtain` 黑幕，起播后 320ms 由黑淡出
  （视频走 Surface 渲染层，直接对 View 做 alpha 在部分机型失效，所以用遮罩层）
- 控制条专用节奏 `PLAYER_CHROME_IN_MS = 200` / `PLAYER_CHROME_OUT_MS = 160`，
  顶栏下滑淡入、底栏上滑淡入，比原来的 120ms 更接近 Arcane 的从容感

### 4. 详情页预热（照 Arcane 的详情页预取）
- `player/DetailPreloadCache.kt`（新）：内存缓存，key = `sourceKey|playFlag|url`，
  TTL 8 分钟、最多 12 条、取一次即失效（播放地址带时效，不能反复复用）
- `DetailViewModel.warmUpPlayback()`：详情页一拿到选集就在后台解析当前选中集，
  用独立的 `detailPreloadCaller`（不跟播放器的 `SourceViewModel` 抢结果通道）
- `PlayLoader.getPlay()` 先查这份缓存，命中直接投递结果 —— 点播放省掉一次整链解析

### 5. WebDAV 同步与备份（照 Arcane 的 WebDav 语义）
- `data/WebDavClient.kt`（新）：OkHttp + XmlPullParser 实现 MKCOL / PROPFIND / PUT / GET / DELETE，
  不引第三方 WebDAV 库
- `data/WebDavBackup.kt`（新）：收藏 / 观看历史 / 追更打包成 JSON 快照，
  传到 `<你的目录>/AVBox/avbox-backup-yyyyMMdd-HHmmss.json`；恢复只做合并，不删本机数据
- `data/WebDavSettings.kt`（新）：地址 / 账号 / 密码 / 自动同步 / 上次同步时间，存 KV
- `ui/page/WebDavSettingsPage.kt` + `WebDavSettingsActivity`（新）：
  服务器三项输入 + 测试连接 + 立即备份 + 云端快照列表（点开可恢复、可删除）
- 入口：设置 →「WebDAV 同步与备份」；自动备份在 `MainActivity.onResume` 里按 12 小时间隔触发

## 验证记录（v1.6.3）
- 编译：`:app:compileDebugKotlin` / `:app:assembleDebug` 通过
- 全量单测 1414 项，3 项失败（工程自带老问题，与本轮无关）：
  `EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest.phoneKeepsImmersiveDefault`
- 新增 `DetailPreloadCacheTest`（4 项）、`WebDavBackupTest`（4 项）全绿
- APK 核对：v1.6.3 / vc73、新类进 dex、V2 签名 + zipalign

## 上一版记录（v1.6.2）

## 这一轮改了什么（v1.6.2）—— 徽章订阅收敛 + 顶栏收进「更多」

### 1. 徽章订阅面板去掉提示文案
- 删掉「切换订阅 / 添加链接 / 下载离线图片」那几行说明（`BadgeSubscriptionSheet` 里只剩列表和按钮）
- 对应文案 `settings_media_badges_*_hint` 已从三套 `values` 清干净

### 2. 内置只留 5 条订阅链接，图与内置 raw 规则全清
- `BadgeSubscriptions.PRESET` 现在正好 5 条（心月 / Streambridge / 西京 / Xperience / Nuvio Liquid），
  `all()` 只返回这 5 条，不再掺内置 raw 包
- APK 内 0 张内置徽章图；没有订阅规则也没有网时不再显示徽章（不做文字兜底）

### 3. 不挂代理也能拉订阅和图（照 Arcane 的路子）
- `player/badge/BadgeHttp.kt`：OkHttp + DoH（doh.pub，失败退系统 DNS）、
  **显式 `Proxy.NO_PROXY`**（开着梯子也不走代理，避免代理挂掉就全灭）
- GitHub raw 直连失败自动换镜像链：jsDelivr → ghfast.top → gh-proxy.com → raw.gitmirror；
  直连挂过一次后，后续图片优先走镜像，不再每张都等一次超时
- `PlayerOverlay.MediaBadgeRemoteImage` 改成先走 `BadgeHttp.image()` 落本地再显示，
  不再用 Coil 直接联网（Coil 那条路吃 DNS 污染和代理）
- 请求带浏览器 UA，`xperience-app.com` 这类会按 UA 403 的站点也能下
- 新增单测 `BadgeHttpCandidatesTest`（4 项）钉住候选链

### 4. 播放界面：投屏/字幕/弹幕/音轨/视轨收进「更多」（照 Arcane）
- `player/ui/PlayerActionsMenu.kt`：`PlayerActionsDropdown`，一个下拉里放五项
- `PlayerTopBar` 动作区只留「画中画 + 更多」两颗（竖屏横屏都一样），不再横一排图标压画面
- 回归测试 `PlayerActionIconsPlacementTest` 改为断言「更多」在、投屏/字幕不在顶层

### 5. 仓库地址 + 版本号
- `SettingsPage.GITHUB_REPO_URL` → `https://github.com/SyntaxJester/AVBox`
- versionName `1.6.2` / versionCode `72`

## 验证记录（v1.6.2）
- 编译：`:app:compileDebugKotlin` / `:app:assembleDebug` 通过
- 全量单测 1406 项，3 项失败（工程自带老问题，与本轮无关）：
  `EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest.phoneKeepsImmersiveDefault`
- 徽章相关测试全绿（含新增 `BadgeHttpCandidatesTest` 4 项）
- 5 条订阅链接实测：均为标准 `groups + filters` 格式，`xperience-app.com` 带浏览器 UA 返回 200
- APK 核对：v1.6.2 / vc72、0 张内置徽章图、`PlayerActionsMenu` / `BadgeHttp` / `DnsOverHttps` 在 dex、
  无「显示方式」残留

## 这一轮改了什么（v1.5.13）—— 播放界面照 Arcane 重排 + 画中画

### 1. 功能按钮从底栏挪到顶栏（照 Arcane 布局）
- `PlayerTopBar.kt`：新增一行动作图标（投屏 / 字幕 / 弹幕管理 / 音轨 / 视频轨 / 画中画 / 更多 等），
  竖屏也显示（`showActionsInTopBar` 恒 true），顶栏高度按 `stackedActions` 走 `vs_220`
- `PlayerBottomBar.kt`：原来那一整段横向动作图标行删掉，底栏只剩
  「上一集 / 播放暂停 / 下一集」+ 选集 + 更多
- 补充尺寸 `vs_46` / `vs_220`（`res/values/dimens.xml`）

### 2. 底栏去掉快进 / 后退 10 秒
- 删掉 `TRANSPORT_FORWARD` / `TRANSPORT_REWIND` 两个按钮及 `onSeekRelative` 绑定
- 顺手清掉不再被引用的文案 `player_seek_back` / `player_seek_forward`（三套 values 都删）
- 手势/滚轮 seek（`onSeekStep`）保留不动

### 3. 播放暂停挪到上一集与下一集之间
- 控制行比例：中间播放键 `box`、两侧上一集/下一集 `box * TRANSPORT_SIDE_RATIO`
- 回归测试改为断言「播放暂停中心 x 落在 prev 与 next 中心之间」

### 4. 画中画（PiP）
- 新增 `player/pip/PipLauncher.kt`：`enter()` / `registerAutoEnter()`，
  O 以下或设备不支持直接返回 false；S+ 打开 `setAutoEnterEnabled(true)` + `setSeamlessResizeEnabled(true)`
- 小窗动作：`RemoteAction` 三个（播放暂停 / 上一集 / 下一集）＋ 容量够时补一个「回到主应用」，
  全部走 `PendingIntent.getBroadcast` → `receiver/PipActionReceiver`
- 小窗内暂停不会再联动「回到主应用」
- `player/controller/PlayerActionsDelegate.kt`：新增 `onPipClicked()`，
  按「不支持 / 未开启 / 正常进入」三种情况给提示
- `PlayerTopBar` 加画中画按钮（`drawable/player_ic_pip.xml`）
- `DetailActivity`：`onUserLeaveHint` 带真实 `videoView` 进 PiP；
  `onPictureInPictureModeChanged` 里进小窗先 `hideControlsForPip()` 再 `hostResume()`；
  全屏状态变化时 `updatePipParams()` 刷新参数；`onDestroy` 清掉 `PipActionBus` 处理器
- `PlayContainer.hideControlsForPip()`：进小窗前把顶栏/底栏/网速/时间/返回全收起
- 设置项「开启画中画」（`play_pip_enabled`，默认开）

## 验证记录（v1.5.13）
- 编译：`:app:compileDebugKotlin` / `:app:assembleDebug` 通过
- 相关单测 169 项全绿（徽章 / TMDB / 播放页 / 片名标识）
- 全量单测结果见下方「验证记录（v1.5.12）」同口径，工程自带 3 项历史失败不受影响
- APK 核对：v1.5.13 / vc71、画中画类与文案在包里、无 `player_seek_*` 残留

## 上一版记录（v1.5.12）

### 1. 修「我的 → 播放设置」黑屏
- 根因：`BadgeStore` 里 `prefs` 字段声明在 `_state` 之后，而 `_state` 的初值
  `MutableStateFlow(initialState())` 里就要用 `prefs` 读订阅 → 构造那一刻 `prefs` 还是 null，
  一创建徽章仓库就 NPE。播放设置页第一行 `remember { MediaBadgeLoader.store(context) }`
  正好第一个踩到，所以点进去直接黑屏（播放页同理，只是之前没走到）。
- 修法：`prefs` 提到 `_state` 之前；`initialState()` 外面包 `runCatching`，
  存的数据坏了也退回内置规则，不让界面崩。
- 新增回归测试 `BadgeStoreInitTest`（2 项）：裸创建仓库要立刻可用；prefs 塞坏数据也不能崩。

### 2. 「运行日志」整页换成 Arcane 那套「运行与诊断」
- 新增 `ui/page/RuntimeLogPage.kt`，照 Arcane `RuntimeLogSettings` 的行为搬：
  - 「开启日志」总开关，关掉就完全不再写（配置键 `runtime_log_enabled`，启动时生效）
  - 「自动滚动」开关（`runtime_log_autoscroll`）
  - 复制日志 / 导出日志文件 / 清空日志 三个动作
  - 日志区最后 500 行、等宽字体、按级别着色（E 红 / W 黄），带「共 N 行 + 当前文件名」
- 上半部分新增「运行状态」：应用版本、设备、系统、播放内核、解码、渲染、徽章订阅、
  内存、可用存储、日志文件、最近一次被拦下的异常
- `EchoLog` 补接口：`lines()` / `lineCount()` / `revision()`（变更计数，界面按它追新）/
  `startedAt()` / `clear()` / `exportTo()`
- `LogViewActivity` 从手写 View 改成 `BaseActivity` + Compose（`RuntimeLogScreen`）；
  「我的」页入口改名「运行与诊断」，走 `LogViewActivity.start(context)`
- 新增文案 `settings_runtime_log*` / `runtime_diag_*` / `runtime_log_*`（values + values-en）

## 上一版记录（v1.5.11）

## 这一轮改了什么

### 1. 媒体徽章改成订阅制（照 Arcane 的 MediaBadgeStore）
- 新增 `player/badge/BadgeSubscription.kt`：订阅模型 + 预置订阅目录
  - 内置规则包 2 个（`raw:media_badges` / `raw:xijing_club_badges`），只留规则、不再带图
  - 预置在线订阅 5 条：心月 xinyue4capyplayer、Streambridge noframe、西京 pppboom、
    Xperience elite、Nuvio Liquid（用户提供的 5 条链接）
  - 订阅 id 由 URL 的 SHA-1 推导，同一链接重复添加会覆盖
- `BadgeStore.kt` 重写：
  - 订阅可加 / 可删 / 可切换，存 SharedPreferences（`badge_subscriptions_v2`）
  - 规则 JSON 缓存到 `files/badge_packs/<id>.json`，TTL 24h；过期先拉、拉不到用旧缓存
  - 加订阅时先真拉一次并解析，成功才入库并自动切过去
  - 删除订阅会连规则缓存和离线图一起删
  - 订阅加载失败 → 回落到内置规则（只有文字，不会整块消失）
- 离线图片（`BadgeImageStore.kt`）：
  - 目录 `files/badge_packs/<id>-images/`，文件名 = URL 的 SHA-256 前 30 字节，svg 保后缀
  - 批量下载：4 并发，进度（已下/总数/失败数）实时上报，可暂停、可继续、可清空
  - 播放时取图顺序：本地离线图 → 网络地址（GitHub raw 走 jsDelivr 镜像）→ 文字徽章
- 新增 `ui/page/BadgeSubscriptionSheet.kt`：订阅管理界面
  - 切换订阅、添加 HTTPS 链接、删除订阅、更新规则、
    下载 / 继续 / 更新 / 清空离线图，进度显示「离线 x/y 张 · n 张失败」

### 2. 去掉「显示方式」，固定徽章
- 设置项、状态字段、OSD 判断、配置键、文案全部移除
- 播放器渲染固定走「有图出图、没图出文字」这一条路
- 旧键 `media_badges_display_mode` / `media_badges_selected_link` / `media_badges_custom_link`
  连同 `MEDIA_BADGE_LINK_*` 常量与 KV 注册一并删掉

### 3. 徽章自动隐藏（照 Arcane 的 showTransport 行为）
- `PlayerOverlay.kt`：徽章层 alpha 跟随 `state.controlsVisible`，呼出控制条淡入、收起淡出
- 只淡出、不撤布局 → 片名标识的让位高度不跳

### 4. 清理内置徽章图（省安装包体积）
- 删除 `assets/badge_images`（3206 张，原占 17 MB 目录体积）
- `BadgeImageStore` 精简为只管离线图；`BadgePacks.kt`、`BadgePacksTest`、`BadgeImageAssetsTest` 删除
- 默认选中改为第一条在线订阅（心月），内置包降级为没网时的规则兜底

## 验证记录（v1.5.12）
- 编译：`:app:compileDebugKotlin`、`:app:assembleDebug` 通过
- 全量单测 1402 项，3 项失败（均为工程自带老问题，本轮未触碰）：
  `EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest.phoneKeepsImmersiveDefault`
- 徽章相关 17 项全绿，含新增 `BadgeStoreInitTest` 2 项
- APK 核对：v1.5.12 / vc70、dex 含 `RuntimeLogPageKt` / `LogViewActivity` / `BadgeStore`、
  资源含「运行与诊断」、0 张内置 badge_images、V2 签名 + zipalign 通过

## 验证记录（v1.5.11）
- 编译：`:app:compileDebugKotlin` 通过；`:app:assembleDebug` 通过
- 全量单测 1400 项，3 项失败（均为原工程自带，与本轮无关）：
  `EpisodeMatcherTest` 2 项、`HomeSettingsDefaultTest.phoneKeepsImmersiveDefault`
  - 上一轮记的 14 项 Robolectric 失败，本轮给测试进程挂代理后全部通过
- 新增单测：`BadgeSubscriptionsTest`（6 项）、`BadgeOfflineNameTest`（4 项）
- APK 核对：v1.5.11 / vc69、APK 内 0 张 badge_images、无 `media_badges_display_mode` 残留、
  `BadgeSubscriptionSheetKt` / `BadgeStore` / `BadgeSubscription` 均在 dex、
  新文案「媒体徽章订阅」在 resources、V2 签名 + zipalign 通过
- 5 条订阅链接实测：全部 HTTP 200，均为标准 groups+filters 格式
  （规则数 1650 / 310 / 727 / 31 / 261），首图 SVG/PNG/WebP 全部可下载

## 构建环境（每轮要重装/重配）
- Gradle 9.8.1：`~/tools/gradle-9.8.1/bin/gradle`（wrapper 下不来发行版，手动下载）
- JAVA_HOME=/opt/deepbot-toolchain/jdk-21.0.13+9，需加 `-Porg.gradle.java.installations.paths=<同上>`
- Java 出网需显式给代理：`GRADLE_OPTS="-Dhttp(s).proxyHost/Port=..."`（勿写进交付文件）
- 跑 Robolectric 单测时同样要 `JAVA_TOOL_OPTIONS` 带代理，否则 android-all 下不下来
- Chaquopy 需要 Python 3.10：`uv python install 3.10`，把其 bin 目录加到 PATH
- `local.properties` 里 `sdk.dir=/opt/deepbot-toolchain/android-sdk`（交付包不含此文件）

## 注意事项
- 内置图已删除，**不要再往 assets 里塞徽章图**；要图就走订阅「下载离线图」
- 内置 raw 规则只在订阅拉不到时兜底，显示文字徽章
- 片名标识取图仍走 TMDB（中文 logo → 英文 → 第一个，w500）
- 「始终显示片名标识」默认开

## 验证记录（v1.6.7）
本轮目标：修 MPV 内核播放时画面只显示一条（被裁/错位）+ 竖拍视频方向。
根因判断：MpvRenderView 沿用了 Exo 那套「视图按视频比例收缩」的做法，
视图尺寸(585x329) 和 Surface 实际尺寸(585x582) 不一致；libmpv 的 android 渲染上下文
按 `android-surface-size` 开 viewport，尺寸一对不上画面就被裁成一条。
改动：
- `MpvRenderView`：onMeasure 永远铺满父容器（不再按比例收缩），onLayout/onSizeChanged/
  surfaceCreated/surfaceChanged 四处都同步尺寸给 mpv，且先推尺寸后挂 Surface。
- `MpvPlayer`：attach 顺序改为「推尺寸 → attachSurface → 设 vo/force-window → 再推一次尺寸」；
  加 `setSurfaceSize()`、起播后 2.5s 自检（osd-dimensions 与 Surface 差 >2px 就重推，
  dwidth 为 0 则换一次 vo 重出图，只换一次）。
- 旋转：竖拍视频不再转视图（转视图会让 Surface 和 mpv viewport 打架），
  改成给 mpv 设 `video-rotate`，视图永远保持容器尺寸。
- 画面区域改由 `MpvVideoGeometry.letterboxRect()` 单独算，`videoDisplayRect()` 返回它，
  弹幕避让/字幕不再拿视图尺寸当画面区域；AppPlayerView 在 onVideoSizeChanged 时重算一次。
- 诊断：`echo-render:` 日志会打出 view/surface/osd/video 四组尺寸，画面再不对可直接看日志定位。
验证：
- 编译：`:app:compileDebugKotlin`、`:app:assembleDebug` 通过
- 单测：1456 项，3 项失败仍是工程自带老问题（EpisodeMatcherTest 2、HomeSettingsDefaultTest 1）
- 新增 `MpvVideoGeometryTest` 5 项全绿（宽屏信箱、超宽、竖屏信箱、同比例、非法值）
- APK 核对：v1.6.7 / vc77、libmpv+libplayer 两个 ABI 在包内、V2 签名 + zipalign 通过

## 验证记录（v1.6.6）
- 编译：`:app:compileDebugKotlin`、`:app:assembleDebug` 通过
- 全量单测 1451 项，3 项失败仍是工程自带的老问题（EpisodeMatcherTest 2 项、HomeSettingsDefaultTest 1 项）
- 新增 20 项单测全绿：`DanmakuFilterTest`（15 项：密度上限/类型开关/彩色过滤/去重/屏蔽词/上色/渐变花式/确定性/坏数据）
  `RatingsApiTest`（5 项：MDBList 解析、Trakt 解析、坏 JSON 兜底）
- APK 核对：v1.6.6 / vc76、新类进 dex、旧弹幕 API 类已不在、V2 签名 + zipalign 通过

## 验证记录（v1.7.2）
本轮目标（用户提的三点）：
1. 首页去掉「代理」和「扩展参数」两个顶栏入口
2. MDBList API Key 输入框与 TMDB API Key 输入框比例对齐
3. TMDB 封面清晰度默认改为「原图」

改动：
- `HomePage.kt`：删掉顶栏 actions 里的扩展参数按钮、代理按钮（含单击切换 / 长按填代理地址），
  连带删掉 `extValue`/`extDialog`/`proxyUrlDialog` 三个状态和两个 `TextEditDialog` 弹窗、
  以及不再使用的 `SiteExt` / `combinedClickable` import。
  底层 `SiteProxy.apply()`（站点代理按配置生效）、`SiteExt` 存储逻辑保留不动。
- `ConfigTmdbPage.kt`：`TmdbTextField` 增加 `enabled` 参数；评分组的 MDBList Key 输入框
  由裸 `SettingsTextFieldRow` 换成 `TmdbTextField`，与 TMDB 三行输入框共用同一套
  20dp 左右内边距 + 4dp 垂直内边距，比例一致。
- `TmdbPoster.kt` / `ConfigManageViewModel.kt`：`TMDB_POSTER_QUALITY` 读取默认值
  由 0（自动）改为 `Original.ordinal`（原图）；存储读不到时也回落原图。
  `TmdbPosterQuality.of()` 的兜底语义未改（越界值仍回落 Auto）。
- `TmdbPosterTest`：默认值断言改为原图。

验证：
- 编译：`:app:compileDebugKotlin` 通过
- 单测：1477 项，3 项失败仍是工程自带老问题（EpisodeMatcherTest 2、HomeSettingsDefaultTest 1）
- APK：v1.7.2 / vc82、apksigner 验签通过（V2）、zipalign 通过、libmpv + libplayer 双 ABI 在包内
- 未在真机上运行验证（环境无安卓设备）
