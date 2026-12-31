package io.legado.app.ui.widget.components.menu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `FontSelectSheet` 与 `FontSelectGrid` 系统默认字体直显契约。
 *
 * 系统默认的 3 种字体直接平铺在字体选择窗口网格首屏，不再隐藏于顶栏下拉菜单中：
 * - `FontSelectSheet` 左侧仅保留调用方显式传入的 `startSheetAction`，不再挂载隐藏下拉菜单；
 * - `systemTypefaces`、`selectedSystemTypeface` 与 `onSelectSystemTypeface` 透传至 `FontSelectGrid`；
 * - 选中系统字体时先调用 `selectTypeface(index)`，再调用 `onDismissRequest()` 关闭弹层。
 */
class FontTypefaceMenuContractTest {

    @Test
    fun systemTypefacesAreDisplayedDirectlyInGridInsteadOfHiddenMenu() {
        val sheet = codeOf(SHEET)
        val grid = codeOf(GRID)
        assertEquals("仍手画菜单", 0, Regex("RoundDropdownMenu").findAll(sheet).count())
        assertEquals("不应在顶栏隐藏系统字体菜单", 0, Regex("SheetMenuAction\\(").findAll(sheet).count())
        assertTrue("左侧操作未保留调用方槽位", sheet.contains("startSheetActions = buildList {"))
        assertTrue("调用方按钮丢失", sheet.contains("startSheetAction?.let(::add)"))
        assertTrue("未向网格透传系统字体列表", sheet.contains("systemTypefaces = systemTypefaces"))
        assertTrue("未向网格透传当前系统字体下标", sheet.contains("selectedSystemTypeface = selectedSystemTypeface"))
        assertTrue("网格未直显系统默认字体卡片", grid.contains("SystemTypefaceItem("))
    }

    @Test
    fun typefaceItemsFollowSystemListAndCloseSheetOnSelect() {
        val sheet = codeOf(SHEET)
        assertTrue("选中回调丢失", sheet.contains("selectTypeface(index)"))
        assertTrue("选完未关闭整个 sheet", sheet.contains("onDismissRequest()"))
    }

    @Test
    fun typefaceMenuNoLongerForcesAppDensity() {
        assertFalse(
            "仍在期待 ProvideAppDensity 包裹菜单项",
            codeOf(SHEET).contains("ProvideAppDensity"),
        )
    }

    private fun codeOf(path: String): String = sourceOf(path)
        .lineSequence()
        .filterNot { line ->
            val trimmed = line.trimStart()
            trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")
        }
        .joinToString("\n")

    private fun sourceOf(path: String): String {
        var directory: File? = File("").absoluteFile
        while (directory != null) {
            val candidate = File(directory, "app/src/main/java/$path")
            if (candidate.isFile) return candidate.readText()
            directory = directory.parentFile
        }
        error("从 ${File("").absolutePath} 向上找不到 $path")
    }

    private companion object {
        const val SHEET = "io/legado/app/ui/widget/components/FontSelectSheet.kt"
        const val GRID = "io/legado/app/ui/widget/components/FontSelectGrid.kt"
    }
}
