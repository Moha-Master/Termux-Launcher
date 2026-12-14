package cafe.jiahui.terminallauncher.search

import com.github.promeg.pinyinhelper.Pinyin

object PinyinUtil {

    fun toPinyin(text: String): String {
        return buildString {
            for (char in text) {
                if (Pinyin.isChinese(char)) {
                    append(Pinyin.toPinyin(char).lowercase())
                } else {
                    append(char.lowercase())
                }
            }
        }
    }

    fun toInitials(text: String): String {
        return buildString {
            for (char in text) {
                if (Pinyin.isChinese(char)) {
                    append(Pinyin.toPinyin(char).first().lowercaseChar())
                } else {
                    append(char.lowercaseChar())
                }
            }
        }
    }
}
