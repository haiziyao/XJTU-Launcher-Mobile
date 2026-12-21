package cn.xjtu.launcher

object LiveBridge {
    init { System.loadLibrary("xjtu_launcher_mobile") }
    external fun request(json: String): String
}
