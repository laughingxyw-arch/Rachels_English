package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class AppUpdaterTest {
    @Test fun semanticVersionComparatorHandlesPrefixAndMultiPartVersions() {
        assertTrue(isNewerSemanticVersion("v2.5.0", "2.4.1"))
        assertTrue(isNewerSemanticVersion("2.4.2", "2.4.1"))
        assertTrue(isNewerSemanticVersion("3.0.0", "2.9.9"))
        assertFalse(isNewerSemanticVersion("v2.5.0", "2.5.0"))
        assertFalse(isNewerSemanticVersion("2.4.9", "2.5.0"))
        assertTrue(isNewerSemanticVersion("v0.2.54", "0.2.53"))
        assertTrue(isNewerSemanticVersion("0.3.0", "0.2.53"))
        assertFalse(isNewerSemanticVersion("v0.2.53", "0.2.53"))
        assertFalse(isNewerSemanticVersion("invalid", "2.5.0"))
    }

    @Test fun summarizesMarkdownReleaseNotesCleanly() {
        val md = """
            # v2.5.0
            - **FSRS 遗忘曲线抽查**：随时刷一词
            - **应用内更新**：一键下载校验安装
            - 其他细节优化
        """.trimIndent()
        val summary = summarizeReleaseNotes(md)
        assertTrue(summary.contains("FSRS 遗忘曲线抽查"))
        assertTrue(summary.contains("应用内更新"))
        assertFalse(summary.contains("**"))
    }
}
