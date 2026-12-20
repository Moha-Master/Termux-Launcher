package cafe.jiahui.terminallauncher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AliasCommandParseTest {

    @Test
    fun bareAliasIsNotAnAliasCommand() {
        assertNull(parseAliasCommandInput("alias", "."))
        assertNull(parseAliasCommandInput("aliases", "."))
    }

    @Test
    fun aliasDotStartsAliasCreation() {
        val parsed = parseAliasCommandInput("alias.", ".")
        assertEquals("", parsed?.aliasName)
        assertNull(parsed?.targetQuery)
    }

    @Test
    fun aliasNameShowsBindHintState() {
        val parsed = parseAliasCommandInput("alias.wx", ".")
        assertEquals("wx", parsed?.aliasName)
        assertNull(parsed?.targetQuery)
    }

    @Test
    fun aliasNameDotShowsNormalLaunchList() {
        val parsed = parseAliasCommandInput("alias.wx.", ".")
        assertEquals("wx", parsed?.aliasName)
        assertEquals("", parsed?.targetQuery)
    }

    @Test
    fun fullAliasCommandParsesTargetQuery() {
        val parsed = parseAliasCommandInput("alias.wx.wechat", ".")
        assertEquals("wx", parsed?.aliasName)
        assertEquals("wechat", parsed?.targetQuery)
    }

    @Test
    fun targetQueryMayContainConnector() {
        val parsed = parseAliasCommandInput("alias.wx.com.taobao", ".")
        assertEquals("wx", parsed?.aliasName)
        assertEquals("com.taobao", parsed?.targetQuery)
    }

    @Test
    fun emptyConnectorDisablesAliasCommand() {
        assertNull(parseAliasCommandInput("alias.wx.wechat", ""))
    }
}