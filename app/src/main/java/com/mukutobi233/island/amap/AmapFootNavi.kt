package com.mukutobi233.island.amap

import com.mukutobi233.island.xposed.Xp

/**
 * 在高德进程内反射调用 `IFootNaviService.startNaviPage` 启动联程步行导航。
 */
internal object AmapFootNavi {
    private const val TAG = "FootNavi: "
    private const val SERVICE = "com.autonavi.bundle.footnavi.api.IFootNaviService"
    private const val MANAGER = "com.autonavi.wing.BundleServiceManager"
    private const val BUNDLE = "com.autonavi.common.PageBundle"
    private const val POINT = "com.autonavi.common.model.GeoPoint"
    private const val KEY_END = "endPoint"
    private const val KEY_END_NAME = "endPointName"

    fun start(cl: ClassLoader, lat: Double, lng: Double, name: String): String {
        return try {
            val point = Xp.findClass(POINT, cl).getConstructor().newInstance()
            point.javaClass.getMethod("setLonLat", Double::class.java, Double::class.java)
                .invoke(point, lng, lat)

            val bundle = Xp.findClass(BUNDLE, cl).getConstructor().newInstance()
            bundle.javaClass.getMethod("putObject", String::class.java, Any::class.java)
                .invoke(bundle, KEY_END, point)
            if (name.isNotEmpty()) {
                bundle.javaClass.getMethod("putString", String::class.java, String::class.java)
                    .invoke(bundle, KEY_END_NAME, name)
            }

            val manager = Xp.findClass(MANAGER, cl).getMethod("getInstance").invoke(null)
                ?: return "BundleServiceManager 为空"
            val service = manager.javaClass.getMethod("getBundleService", Class::class.java)
                .invoke(manager, Xp.findClass(SERVICE, cl))
                ?: return "IFootNaviService 不可用"

            service.javaClass.getMethod("startNaviPage", bundle.javaClass).invoke(service, bundle)
            Xp.log("${TAG}已调起步行导航 -> $name ($lat, $lng)")
            "ok"
        } catch (t: Throwable) {
            Xp.w("${TAG}调起步行导航失败: $t")
            "error: $t"
        }
    }
}
