package top.wkbin.yun139

/**
 * 浅色 / 深色两套调色板。
 *
 * key 与 MainActivity 的 C_* 变量名严格一一对应，
 * 由 [DarkMode.applyPalette] 写回，从而让 MainActivity 里
 * 所有 Color.parseColor(C_XXX) 的调用点自动跟随主题变化。
 */
object DarkPalette {

    /** 浅色（= 改造前的原配色，保证自用版像素级不变） */
    fun light(): Map<String, String> = mapOf(
        "C_PRIMARY"      to "#2F6BFF",
        "C_PRIMARY_DARK" to "#1C46CF",
        "C_BG"           to "#F2F5FB",
        "C_TEXT"         to "#182345",
        "C_SUB"          to "#7787A6",
        "C_OK"           to "#12B886",
        "C_OK_BG"        to "#E3F8F0",
        "C_ERR"          to "#F0566B",
        "C_ERR_BG"       to "#FDECEF",
        "C_WARN"         to "#B9770E",
        "C_WARN_BG"      to "#FFF3E0",
        "C_GRAY_BG"      to "#EDF1F9",
        "C_BLUE2"        to "#5B8DFF",
        "C_BEAN"         to "#F5B73F",
        "C_DEEP"         to "#1658D4"
    )

    /** 深色：背景压到近黑蓝，正文提亮，强调色略提饱和以保持对比度 */
    fun dark(): Map<String, String> = mapOf(
        "C_PRIMARY"      to "#4A80FF",
        "C_PRIMARY_DARK" to "#2F6BFF",
        "C_BG"           to "#0E1420",
        "C_TEXT"         to "#E6ECF7",
        "C_SUB"          to "#8A99B5",
        "C_OK"           to "#2ECC8F",
        "C_OK_BG"        to "#122D26",
        "C_ERR"          to "#FF6B80",
        "C_ERR_BG"       to "#2E1720",
        "C_WARN"         to "#F0A93B",
        "C_WARN_BG"      to "#2B2312",
        "C_GRAY_BG"      to "#19212F",
        "C_BLUE2"        to "#6E9CFF",
        "C_BEAN"         to "#F7C04A",
        "C_DEEP"         to "#3D7BFF"
    )

    fun of(dark: Boolean): Map<String, String> = if (dark) dark() else light()
}
