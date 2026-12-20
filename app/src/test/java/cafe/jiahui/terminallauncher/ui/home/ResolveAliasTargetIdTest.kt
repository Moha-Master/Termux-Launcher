package cafe.jiahui.terminallauncher.ui.home

import cafe.jiahui.terminallauncher.model.AliasDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResolveAliasTargetIdTest {

    @Test
    fun concreteIdPassesThrough() {
        val byName = mapOf("wx" to AliasDefinition("wx", "com.tencent.mm/.ui.LauncherUI"))
        assertEquals("com.tencent.mm/.ui.LauncherUI", resolveAliasTargetId("com.tencent.mm/.ui.LauncherUI", byName))
    }

    @Test
    fun singleHopResolves() {
        val byName = mapOf("wx" to AliasDefinition("wx", "com.tencent.mm/.ui.LauncherUI"))
        assertEquals("com.tencent.mm/.ui.LauncherUI", resolveAliasTargetId("alias:wx", byName))
    }

    @Test
    fun chainResolvesToConcrete() {
        val byName = mapOf(
            "a" to AliasDefinition("a", "alias:b"),
            "b" to AliasDefinition("b", "cmd:config"),
        )
        assertEquals("cmd:config", resolveAliasTargetId("alias:a", byName))
    }

    @Test
    fun cycleReturnsNull() {
        val byName = mapOf(
            "a" to AliasDefinition("a", "alias:b"),
            "b" to AliasDefinition("b", "alias:a"),
        )
        assertNull(resolveAliasTargetId("alias:a", byName))
    }

    @Test
    fun danglingAliasReturnsNull() {
        val byName = mapOf("a" to AliasDefinition("a", "alias:ghost"))
        assertNull(resolveAliasTargetId("alias:a", byName))
    }

    @Test
    fun missingAliasNameReturnsNull() {
        val byName = emptyMap<String, AliasDefinition>()
        assertNull(resolveAliasTargetId("alias:wx", byName))
    }
}
