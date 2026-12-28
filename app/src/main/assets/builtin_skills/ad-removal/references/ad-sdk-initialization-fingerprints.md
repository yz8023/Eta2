# Android 广告 SDK 初始化指纹（按需参考）

这些条目来自用户整理的厂商类名与方法描述符，只是 JADX / DEX 搜索线索；**没有逐个对应 SDK 版本验证**。混淆、改包、旧版/新版 SDK 都可能改变类名和签名。命中后必须在目标 APK 中确认类存在、参数/返回值一致，并追到应用侧调用者；不要直接按表改写。

## 常见广告 SDK

| 厂商 / SDK | 包名或类名候选 | 初始化 / 状态方法候选 |
|---|---|---|
| 腾讯优量汇 / 广点通 | `com.qq.e.comm.managers.GDTAdSdk`, `GDTADManager` | `init(Context,String)`, `initWith(Context,String)`, `isInitialized()`, `initWithoutStart(Context,String)` |
| 腾讯音乐 TME Ads | `com.tencentmusic.ad.TMEAds` | `init(Context,String,InitParams)`, `isInitialized()` |
| 百度百青藤 | `com.baidu.mobads.sdk.api.BDAdConfig` | `init()`（实例/静态形式需从目标 DEX 核实） |
| 荣耀广告 | `com.hihonor.adsdk.base.HnAds` | `init(Context,HnAdConfig)` |
| 京东云 / JAD | `com.jd.ad.sdk.JadYunSdk` | `init(Application,JadYunSdkConfig)` |
| 快手 | `com.kwad.sdk.api.KsAdSDK` | `init(Context,SdkConfig)` |
| 小米 MSA | `com.miui.zeus.mimo.sdk.MimoSdk` | `init(Context,InitCallback)` |
| Mintegral / 汇量 | `com.mbridge.msdk.MBridgeSDK`, `com.mbridge.msdk.system.a` | `init(Map,Application)`、`init(Map,Context)` 及带 `SDKInitStatusListener` 的重载；`system.a.a()` 仅作搜索词 |
| OPPO | `com.heytap.msp.mobad.api.MobAdManager` | `init(Context,String,InitParams)`，以及带 `IInitListener` 的重载 |
| Sigmob | `com.sigmob.windad.WindAds`, `WindAdOptions` | `sharedAds()`, `init(Context,WindAdOptions,OnInitializationListener)`, `isInit()` |
| 穿山甲 / Pangle | `com.bytedance.sdk.openadsdk.TTAdSdk`, `TTAdManager`, `TTAdNative` | `init(Context,TTAdConfig)`、带 `InitCallback` 的重载、`getAdManager()`, `createAdNative(Context)` |
| Vivo | `com.vivo.mobilead.manager.VivoAdManager` | `init(Application,VAdConfig,VInitCallback)` |
| Unity Ads | `com.unity3d.ads.UnityAds` | `initialize(Context,String,boolean,IUnityAdsInitializationListener)`, `isInitialized()` |
| TapTap Ad | `com.tapsdk.tapad.TapAdManager`, `TapAdSdk` | `init(Context,TapAdConfig)` |
| Yandex Mobile Ads | `com.yandex.mobile.ads.common.MobileAds` | `initialize(Context,InitializationListener)` |
| Google Mobile Ads | `com.google.android.gms.ads.MobileAds` | `initialize(Context)`、带 `OnInitializationCompleteListener` 的重载 |
| TradPlus | `com.tradplus.ads.open.TradPlusSdk`, `com.tradplus.ads.base.TradPlus` | `initSdk(Context,String)`, `initSDK(Context,String)` |
| AnyThink / TopOn | `com.anythink.core.api.ATSDK` | `init(Context,String,String)` |
| 阿里妈妈 Tanx | `com.alimm.tanx.ui.TanxSdk` | `init(Application,TanxConfig,TanxInitListener)` |
| AggMore | `com.aggmoread.sdk.client.AMSdk` | `init(Context,AMAdConfig)` |
| 趣盟 | `com.qumeng.advlib.api.AiClkAdManager` | `init(Context,String)` |
| BeiZi / AdScope | `com.beizi.fusion.BeiZis` | `init(Context,String,BeiZiCustomController)` |
| WindMill | `com.windmill.sdk.WindMillAd` | `initSDK(Context,String,WindMillAdInitListener)`, `isInit()` |
| ADSuyi | `cn.admobiletop.adsuyi.ADSuyiSdk` | 检索 `init`，精确签名从目标 DEX 确认 |
| Noah / UC | `com.noah.api.NoahSdk` | `init(Application,NoahSdkConfig,GlobalConfig)` |
| Appic / APSDK | `com.ap.android.trunk.sdk.core.APSDK` | `init(Context,String,...)`；参数类型需核实 |
| Maplehaze / MHAdSDK | `com.maplehaze.adsdk.MaplehazeSDK` | `init(Context)` |
| ConvergeMob | `com.convergemob.naga.NagaSdk` | `init(Context,NagaSdkConfig)` |
| Ptg / 泛为 Fancy | `com.ptg.adsdk.lib.PtgAdSdk` | `init(Context,PtgSDKConfig)` 及回调重载；`isInitialized()` |
| SmartDigiMkt | `com.smartdigimkt.sdk.api.SDMSDK` | `init(Context,SDMInitConfig)` |
| Ubixnow / 即刻聚合 | `com.ubixnow.core.api.UMNAdManager` | `init(Context,UMNAdConfig)`, `initSDK(UMNAdConfig)` |
| Moqi | `com.moqi.sdk.MQSDK` | `initSdk(Application,String,String)` |

## 不能混为“广告初始化”的项

- `com.huawei.openalliance.ad.inter.IHiAd` 的 `isEnableUserInfo()` / `enableUserInfo(boolean)` 是用户信息相关开关线索，不足以证明它是广告 SDK 总初始化入口。
- `UMConfigure` 可能是友盟基础 SDK；即使同包中有 Union Ads，也要区分分析/统计初始化与广告请求。
- `TTAdManager.createAdNative()`、`GDTADManager.isInitialized()`、`isInit()` 等通常是能力或状态调用，不是可直接屏蔽的广告位。
- 同一应用可同时包含聚合 SDK、多个广告网络和自有广告层。只屏蔽一个总初始化方法，可能留下自有广告，也可能破坏非广告功能。

## 确认流程

1. JADX 搜包名、字符串、广告位类与 `Application` 初始化调用点；在 smali/DEX 中核对完整方法描述符和调用类型。
2. 从 SDK 初始化反向追到应用自己的广告请求/展示调用，再从具体广告 UI 正向验证。SDK 存在不代表该页面真的通过它展示。
3. 优先在应用侧广告请求、加载成功回调或展示入口做最小修改；只有确认某个 SDK 总开关仅服务广告时，才评估阻止其初始化。
4. 保持登录、支付、同意管理、更新校验、非广告网络请求与核心页面不变；分别验证启动、核心流程和广告位。
5. 报告目标 APK、SDK 版本/证据、实际改动点与未验证项。不要把上表内容称为官方当前签名。
