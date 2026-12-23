package com.reau.app.video

/** What an independent reference in Python gives for [ScreenNetBar] (model 60af1f19c462) on the synthetic pictures of its test: the logits and the confidence as float bits, the class as its ordinal. Generated with the tables. */
internal object ScreenNetBarVectors {
    const val MODEL = "60af1f19c462"

    class Row(val name: String, val logits: IntArray, val screen: Int, val confidence: Int)

    val rows = listOf(
        Row("app:black", intArrayOf(1078548542, -1079142407, -1069665163, 1067934901), 4, 0),
        Row("app:white", intArrayOf(1057149173, -1072060498, -1072632414, 1078073659), 3, 1063972348),
        Row("app:gray46", intArrayOf(-1099530158, -1067117006, 1059176592, 1074354243), 4, 1061332571),
        Row("app:noise", intArrayOf(1068577148, 1083256978, 1061472059, -1063509749), 1, 1064315988),
        Row("app:gradient", intArrayOf(1079089566, 1079535790, -1083163102, -1064869830), 4, 1057346693),
        Row("app:blackbars", intArrayOf(-1070598012, -1078263872, 1083874119, 1052590678), 2, 1065123179),
        Row("app:darkoverwhite", intArrayOf(1076114189, -1088777802, -1064557725, 1078402766), 4, 1059033108),
        Row("app:whiteoverdark", intArrayOf(-1067153258, 1057128624, -1077409228, 1082962305), 3, 1064969016),
        Row("app:gray63edge", intArrayOf(1014586656, -1065468286, 1076292850, 1066245551), 4, 1061492448),
        Row("app:darktop48", intArrayOf(1058862415, -1064663478, -1141684233, 1076171990), 4, 1062370385),
        Row("app:menugrid", intArrayOf(-1066389314, 1089372957, -1072305726, 1059892878), 1, 1065332995),
        Row("app:spotifylike", intArrayOf(-1103576855, -1072030536, 1086753798, -1067992995), 2, 1065320767),
        Row("app:leanstoother", intArrayOf(-1073377739, -1067459407, 1082292947, 1063524874), 2, 1064647153),
        Row("app:gray106edge", intArrayOf(-1075730264, -1071339687, 1080944101, 1062712189), 2, 1064366856),
        Row("pretos2355", intArrayOf(1075153297, -1092779393, -1076459000, 1058650930), 4, 1061922782),
        Row("pretos2356", intArrayOf(1076101966, -1087383304, -1077245986, 1057339391), 4, 0),
        Row("listras_x12", intArrayOf(1074922397, 1055944373, 1071109416, -1065328589), 4, 1058349484),
        Row("listras_y12", intArrayOf(-1069231498, -1066981824, 1075395277, 1079023111), 4, 1060358687),
        Row("xadrez", intArrayOf(-1075378177, 1081998486, 1080513401, -1063106271), 4, 1058415709),
        Row("grade13x9", intArrayOf(-1061323305, 1087096489, 1049706788, 1070202226), 1, 1065177312),
        Row("grade20x12", intArrayOf(-1062789642, 1085436410, 1065635274, 1063604891), 1, 1065025261),
    )
}
