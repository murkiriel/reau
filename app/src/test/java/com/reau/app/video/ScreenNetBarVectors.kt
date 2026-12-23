package com.reau.app.video

/** What an independent reference in Python gives for [ScreenNetBar] (model 077cc2475084) on the synthetic pictures of its test: the logits and the confidence as float bits, the class as its ordinal. Generated with the tables. */
internal object ScreenNetBarVectors {
    const val MODEL = "077cc2475084"

    class Row(val name: String, val logits: IntArray, val screen: Int, val confidence: Int)

    val rows = listOf(
        Row("app:black", intArrayOf(1083048817, -1082481420, -1067662908, 1065915912), 4, 0),
        Row("app:white", intArrayOf(1051120273, -1068087426, -1082063805, 1075406209), 4, 1063008338),
        Row("app:gray46", intArrayOf(-1082937590, -1068434377, 1070687256, 1074695832), 4, 1059067151),
        Row("app:noise", intArrayOf(1038091808, 1084361926, 982503552, -1063856609), 1, 1065130821),
        Row("app:gradient", intArrayOf(1075750523, 1080260169, -1096705645, -1063864885), 4, 1060890845),
        Row("app:blackbars", intArrayOf(-1068171056, -1066245050, 1085121165, 1058168140), 2, 1065219208),
        Row("app:darkoverwhite", intArrayOf(1083261467, -1088306892, -1061171101, 1074536814), 0, 1063812850),
        Row("app:whiteoverdark", intArrayOf(-1068101740, 1067057755, -1071248452, 1082301254), 3, 1064432147),
        Row("app:gray63edge", intArrayOf(-1081759272, -1066832242, 1080455273, 1067668053), 2, 1063715990),
        Row("app:darktop48", intArrayOf(1055748049, -1067441102, 1059236059, 1076269144), 4, 1061892537),
        Row("app:menugrid", intArrayOf(-1067427688, 1089515799, -1093611572, -1078753963), 1, 1065344674),
        Row("app:spotifylike", intArrayOf(-1071259847, -1068245890, 1087682923, -1090266017), 2, 1065337805),
        Row("app:leanstoother", intArrayOf(-1070651732, -1065251567, 1084240651, 1062997155), 2, 1065083033),
        Row("app:gray106edge", intArrayOf(-1080264049, -1064852506, 1083711982, 1049851978), 2, 1065119073),
        Row("pretos2355", intArrayOf(1074192044, 1014470576, -1101443762, -1082002695), 4, 1061830517),
        Row("pretos2356", intArrayOf(1074656218, -1106600611, -1105696796, -1081802842), 4, 0),
        Row("listras_x12", intArrayOf(1076610062, 1069618967, 1062453958, -1063454299), 4, 1060024745),
        Row("listras_y12", intArrayOf(-1069620636, -1066099475, 1076635582, 1076209823), 4, 1057367257),
        Row("xadrez", intArrayOf(-1064996516, 1086732922, 1067358914, -1070502450), 1, 1065233228),
        Row("grade13x9", intArrayOf(-1061677343, 1087281063, 1067120213, 1061327297), 1, 1065209563),
        Row("grade20x12", intArrayOf(-1062306928, 1085447774, 1042318673, 1066397128), 1, 1065088789),
    )
}
