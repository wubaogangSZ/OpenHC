import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

// 发布签名：密钥不进仓库。环境变量 OPENHC_SIGNING 或 local.properties 里的 openhc.signing 指向一份配置文件
// （storeFile、storePassword、keyAlias、keyPassword）；都没有时正式包不签名，调试包照常用调试密钥。
val signingProperties: Properties? = (
    providers.environmentVariable("OPENHC_SIGNING").orNull
        ?: localProperties.getProperty("openhc.signing")
    )
    ?.takeIf { it.isNotBlank() }
    ?.let { path -> Properties().apply { file(path).inputStream().use { load(it) } } }

// 连接参数（openhc-identity.json，格式见 docs/identity.example.json）：不进仓库，构建时从本机目录打进 assets。
// 环境变量 OPENHC_IDENTITY_DIR 优先，其次 local.properties 的 openhc.identity.dir；都没有就不打包，装上后首页提示缺少。
val identityFileName = "openhc-identity.json"
val identityDir: File? = (
    providers.environmentVariable("OPENHC_IDENTITY_DIR").orNull
        ?: localProperties.getProperty("openhc.identity.dir")
    )
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
    ?.also { dir ->
        val names = dir.listFiles()?.map { it.name }?.sorted()
        require(names == listOf(identityFileName)) {
            "连接参数目录 $dir 里必须只有 $identityFileName（实际：$names），防止把别的私有文件打进安装包"
        }
    }

android {
    namespace = "io.github.gcbond.openhc"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.gcbond.openhc"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // versionCode = 主版本 × 10000 + 次版本 × 100 + 补丁号。
        // 这个分支是「上游 + 安卓 6.0/7.x 车机适配」的衍生版：跟上游一样加 100 区分开，
        // 装到车机上时一眼能看出跑的是哪个包（上游 0.3.0 是 300，本分支是 400）。
        // 400 起：合并上游 0.3.0——本分支相对上游只剩「下探到安卓 6.0」（旧接口开热点、蓝牙地址多路探测、
        // 设置页自动读取本机蓝牙地址）和诊断日志导出的增强。
        // 此前 main 是 308（上游 0.2.7 衍生版）、android4 分支是 40210。
        // 401 起：0.3.0 之后的两个小修（播视频音画不同步、语音助手回答声音变小）合成一次小版本。
        // 402 起：鸿蒙 2.0（HiCar 13.x / 14.x）扫码后一直卡在「正在连接」，连不上。这台车机的热点网卡没烧录 MAC，
        // BSSID 是 `00:00:8c:2b:4e:2c` 这种默认值；但 BSSID 无效不是充分原因——鸿蒙 NEXT / 4.2 走同一个热点
        // 能正常连，只有老 HiCar 连不上。改用 WiFi 直连（组主 MAC 由系统分配 `02:…:0e:2c`）老 HiCar 就能连，
        // Mate 20 X 和 P20 Pro 都验证过，5 GHz 解码延迟 11~14 ms、丢帧 0。
        // 所以这一版给首页「扫码连接」卡片右上角加一个切换图标，点一下在「扫码连接（热点）」和「扫码连接（直连）」
        // 之间换，卡片标题跟着变（卡片里的说明两种模式共用一条，免得切换后高度跳动），模式相关的提示放在卡片下方
        // （热点模式下提醒鸿蒙 2.0 的手机只能用直连）。设置页的「无线方式」照旧，两边是同一项；选着「车机自带热点」
        // 时不显示这个图标，免得一键把配置顶掉。另外热点 BSSID 像没烧录的默认值时在诊断日志里写明原因。
        // 不做自动切换：开热点时系统已把车机 WiFi 关了，建直连组却要求 WiFi 开着，自动切必然失败（实测踩过）。
        // 403 起：对齐 GitHub 上最新发布（v-0.3.2-android6-v402）递增——这一版把「快速连接」改成设置项、
        // 默认开着，首页两个按钮照上面两张卡片的宽度各占一半；另外补上蓝牙自检、让车机连这台手机、查看连接日志、
        // 诊断日志另存到指定目录等几项（这些只在本地做过，没单独发过版）。
        // 404 起：有线连接补上「用户态协议栈」这条路（原来只有 TUN），并加三档「有线连接方式」——
        // 自动（默认，有 VPN 授权走 TUN、没有就降级到用户态协议栈）/ 总是 TUN / 总是用户态协议栈。
        // 车机上常开代理（Clash 之类）时选用户态协议栈，两者不抢 VPN。首页「快速回连」默认改成关闭；
        // 405：文案「快速连接」→「快速回连」（拨的是上次连成功过的那台，叫回连才准）。
        // 406：修「总是 TUN」档点「授权 VPN（必须）」不弹系统授权页（continueStart 里按档位补上授权，
        // 用户态协议栈档不再白弹一次）；有线路由只在 beginAttempt 算一次，避免两个执行器都启撞
        // 「start 只能调用一次」；认证失败 NotTrusted 不再被「这次插入已经用过，要拔线重插」盖住。
        versionCode = 406
        versionName = "0.3.4-android6"
    }

    sourceSets {
        getByName("main") {
            identityDir?.let { assets.srcDir(it) }
        }
    }

    signingConfigs {
        signingProperties?.let { props ->
            create("release") {
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 代码压缩等协议层稳定后再开；开之前要先补齐保留规则。
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            // BouncyCastle（core:auth 用）和 jspecify 都带了这份 OSGi 清单，打包时重名；安卓用不到 OSGi 清单。
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
}

dependencies {
    implementation(project(":core:common"))
    // 会话编排：把四个协议层串成一次有线连接，执行器用 java.net，安卓上直接用。
    implementation(project(":core:session"))
    implementation(project(":platform"))
    // 连接状态用 StateFlow 交给界面。
    implementation(libs.kotlinx.coroutines.core)
    // 无线连接页显示配对二维码（Apache-2.0）。
    implementation(libs.zxing.core)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}
