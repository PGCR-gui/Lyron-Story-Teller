package gui.pgcr.storyteller

// GERADO a partir de app/src/main/res: ids dos recursos usados pelo código compartilhado (no Android o R é gerado pelo AGP).
// Só os arquivos de imagem (png/jpg) e fontes (ttf/otf) entram; XML de vetor do Android não é usado aqui.

internal object R {
    object drawable {
        const val bg_info = 0x7f010001
        const val classif_10 = 0x7f010002
        const val classif_12 = 0x7f010003
        const val classif_14 = 0x7f010004
        const val classif_16 = 0x7f010005
        const val classif_18 = 0x7f010006
        const val classif_6 = 0x7f010007
        const val classif_livre = 0x7f010008
        const val ic_launcher_foreground = 0x7f010009
        const val placa = 0x7f01000a
        const val reader_bg_ash = 0x7f01000b
        const val reader_bg_crimson = 0x7f01000c
        const val reader_bg_crumpled = 0x7f01000d
        const val reader_bg_gold = 0x7f01000e
        const val reader_bg_stain = 0x7f01000f
        const val search_plaque = 0x7f010010
        const val shelf_back = 0x7f010011
        const val shelf_board = 0x7f010012
    }
    object font {
        const val better_vcr = 0x7f010013
        const val gak_tahu = 0x7f010014
        const val grim_creeper = 0x7f010015
        const val juliametal_regular = 0x7f010016
        const val lyron_wordmark = 0x7f010017
        const val matcha_style = 0x7f010018
        const val open_antique_tuscan_regular = 0x7f010019
        const val pixelise = 0x7f01001a
        const val qtokcorral_ext = 0x7f01001b
        const val ryga = 0x7f01001c
        const val shareit = 0x7f01001d
        const val stena = 0x7f01001e
        const val terminal_16_unicode = 0x7f01001f
    }
}

/** Caminho dentro do classpath (a pasta res do Android entra como recursos do app de Windows). */
internal fun desktopResourcePath(id: Int): String? = when (id) {
    0x7f010001 -> "drawable-nodpi/bg_info.jpg"
    0x7f010002 -> "drawable/classif_10.png"
    0x7f010003 -> "drawable/classif_12.png"
    0x7f010004 -> "drawable/classif_14.png"
    0x7f010005 -> "drawable/classif_16.png"
    0x7f010006 -> "drawable/classif_18.png"
    0x7f010007 -> "drawable/classif_6.png"
    0x7f010008 -> "drawable/classif_livre.png"
    0x7f010009 -> "drawable-nodpi/ic_launcher_foreground.png"
    0x7f01000a -> "drawable-nodpi/placa.jpg"
    0x7f01000b -> "drawable-nodpi/reader_bg_ash.jpg"
    0x7f01000c -> "drawable-nodpi/reader_bg_crimson.jpg"
    0x7f01000d -> "drawable-nodpi/reader_bg_crumpled.jpg"
    0x7f01000e -> "drawable-nodpi/reader_bg_gold.jpg"
    0x7f01000f -> "drawable-nodpi/reader_bg_stain.jpg"
    0x7f010010 -> "drawable-nodpi/search_plaque.jpg"
    0x7f010011 -> "drawable-nodpi/shelf_back.jpg"
    0x7f010012 -> "drawable-nodpi/shelf_board.jpg"
    0x7f010013 -> "font/better_vcr.ttf"
    0x7f010014 -> "font/gak_tahu.ttf"
    0x7f010015 -> "font/grim_creeper.ttf"
    0x7f010016 -> "font/juliametal_regular.ttf"
    0x7f010017 -> "font/lyron_wordmark.ttf"
    0x7f010018 -> "font/matcha_style.ttf"
    0x7f010019 -> "font/open_antique_tuscan_regular.otf"
    0x7f01001a -> "font/pixelise.ttf"
    0x7f01001b -> "font/qtokcorral_ext.otf"
    0x7f01001c -> "font/ryga.ttf"
    0x7f01001d -> "font/shareit.ttf"
    0x7f01001e -> "font/stena.ttf"
    0x7f01001f -> "font/terminal_16_unicode.ttf"
    else -> null
}
