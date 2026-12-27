package io.github.mangi.eta.agent.tool.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundLaunchIntentPolicyTest {
    @Test
    fun onlyExplicitForegroundRequestsAllowMainDisplayLaunch() {
        assertTrue(ForegroundLaunchIntentPolicy.explicitlyRequested("把相册前台打开给我看"))
        assertTrue(ForegroundLaunchIntentPolicy.explicitlyRequested("Please show me the app on the main display"))
        assertFalse(ForegroundLaunchIntentPolicy.explicitlyRequested("打开相册处理一下"))
        assertFalse(ForegroundLaunchIntentPolicy.explicitlyRequested("给我看相册的图片数量"))
    }

    @Test
    fun backgroundAndNoInterruptionInstructionsOverrideForegroundPhrases() {
        assertFalse(
            ForegroundLaunchIntentPolicy.explicitlyRequested("不要前台打开，后台处理即可"),
        )
        assertFalse(
            ForegroundLaunchIntentPolicy.explicitlyRequested("保持当前应用，不要切换到前台显示"),
        )
    }
}
