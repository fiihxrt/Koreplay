package com.github.tvbox.osc.mobile.ext.zhuiju

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.PersonaSection
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.PersonaStats
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.PrismThemeScope
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.TimeMachineSection
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.YearMoviesScreen
import com.orhanobut.hawk.Hawk
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 定版对照渲染：原生组件 JVM 真渲染截图（演示统计与效果页一致，代表海报真图内嵌） */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi", application = android.app.Application::class)
class TimeMachineScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun posterFile(name: String, b64: String): String {
        val f = File(System.getProperty("java.io.tmpdir"), name)
        if (!f.exists()) f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
        return f.absolutePath
    }

    private val reps: Map<Int, String>
        get() = mapOf(
            2025 to "https://pan.lubao88.dpdns.org/pan/poster/gme5855df10585.jpg",
            2023 to "https://pan.lubao88.dpdns.org/pan/poster/gm7877541f9e3b.jpg",
        )

    private val demoStats = PersonaStats(
        watched = 268, favoriteType = "剧情/悬疑", collections = 37, loaded = true,
    )

    @Composable
    private fun Page() {
        MaterialTheme(colorScheme = lightColorScheme()) {
            PrismThemeScope {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFFF7EEF2), Color(0xFFF3F0F5), Color(0xFFECEEF3)),
                            ),
                        )
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 32.dp),
                ) {
                    Text(
                        "国漫热番",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF14161D),
                        modifier = Modifier.padding(start = 18.dp, top = 20.dp),
                    )
                    Row(Modifier.padding(start = 18.dp, top = 12.dp)) {
                        listOf("九霄剑主", "闽都侠仙传", "三体短篇集").forEach { name ->
                            Column(Modifier.width(112.dp).padding(end = 12.dp)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(150.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(Color(0xFFD8DCE6)),
                                )
                                Text(name, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                                Text("2026", fontSize = 12.sp, color = Color(0xFF8A8194))
                            }
                        }
                    }
                    TimeMachineSection(horizontalPad = 18.dp, repPosters = reps, onOpenYear = {})
                    PersonaSection(horizontalPad = 18.dp, statsOverride = demoStats)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    private fun setGender(gender: String) {
        runCatching { Hawk.init(ApplicationProvider.getApplicationContext()).build() }
        Hawk.put("zhuiju_persona_gender", gender)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(4500)
        compose.waitForIdle()
        compose.onNodeWithTag("shot").captureRoboImage("build/shots/$name")
    }

    @Test
    fun portraitMale() {
        setGender("male")
        compose.setContent { Box(Modifier.fillMaxSize().testTag("shot")) { Page() } }
        capture("tm-portrait-male.png")
    }

    @Test
    fun portraitFemale() {
        setGender("female")
        compose.setContent { Box(Modifier.fillMaxSize().testTag("shot")) { Page() } }
        capture("tm-portrait-female.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w915dp-h412dp-land-xxhdpi", application = android.app.Application::class)
    fun landscapeMale() {
        setGender("male")
        compose.setContent { Box(Modifier.fillMaxSize().testTag("shot")) { Page() } }
        capture("tm-landscape-male.png")
    }

    @Test
    fun yearList2026() {
        val posterBase = "https://pan.lubao88.dpdns.org/pan/poster/"
        val items = listOf(
            "蜘蛛侠系列" to "1912246309331603504", "听银" to "hot64c67cb22d33",
            "她的引力" to "hot8b143f9599fc", "山村怪谈" to "hot75fb7b5e5576",
            "镇魂街 第五季" to "hot3457663c9975", "我们生活在南京" to "hot75492bfbfcab",
            "星门" to "hot37f19179367d", "法警小队 第二季" to "hote0616f101787",
            "士兵荣耀" to "hotbc47dec9c2fb", "绑架游戏" to "hot6a27622a2c55",
            "地狱占星师" to "hot23413688e4d7", "直到T恤干透" to "hota2b1116e1973",
        ).mapIndexed { i, (title, id) ->
            RecommendItem(
                id = "shot_$i", type = "movie", title = title, year = "2026",
                posterPath = posterBase + id + ".jpg", backdropPath = "",
            )
        }
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                PrismThemeScope {
                    Box(Modifier.fillMaxSize().testTag("shot")) {
                        YearMoviesScreen(
                            year = 2026,
                            bottomInset = PaddingValues(0.dp),
                            onBack = {},
                            onOpen = {},
                            previewItems = items,
                        )
                    }
                }
            }
        }
        capture("tm-year-2026.png")
    }
}
