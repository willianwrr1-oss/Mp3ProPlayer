package com.willian.mp3pro.ui.skins

/**
 * Visuais do player. A escolha do usuário fica salva no aparelho.
 * Todos usam a tela inteira: "pagina" é a pasta em assets com a página de cada um (ver SomSkin).
 */
enum class PlayerSkin(val id: String, val label: String, val pagina: String) {
    NOGUEIRA("nogueira", "Toca-discos em nogueira", "nogueira"),
    DECK("deck_fita", "Deck cassete", "fita"),
    ROLO_ALUMINIO("rolo_aluminio", "Rolo em alumínio", "rolo"),
    AMPLIFICADOR("amp", "Amplificador com VU", "amp"),
    VALVULADO("valvulado", "Valvulado", "valvulado"),
    CD("cd", "CD player", "cd"),
    SOM_COMPLETO("som_completo", "Som completo", "som_completo"),
    BOOMBOX("boombox", "Boombox", "boombox"),
    RADIO("radio", "Rádio de madeira", "radio"),
    MONITOR("monitor", "Caixa de estúdio", "monitor"),
    SOM("som", "Aparelho de som Aurora", "som");

    companion object {
        // quem tinha um visual antigo salvo passa para o toca-discos em nogueira
        fun fromId(id: String): PlayerSkin = entries.firstOrNull { it.id == id } ?: NOGUEIRA
    }
}
