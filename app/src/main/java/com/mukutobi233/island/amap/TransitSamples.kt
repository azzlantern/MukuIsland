package com.mukutobi233.island.amap

/**
 * 纯 Kotlin 的测试与预览样本载荷（无任何 Android 运行时依赖，供 JVM 单测、高德模拟通路与调试页共用）。
 */
internal object TransitSamples {
    val DEMO_METRO_RIDING: String = """
        {
          "status": "3",
          "entityId": "mukuisland-demo-ride",
          "destStation": "天安门东",
          "exitName": "B口",
          "guideInfo": "2站 换乘1号线",
          "totalDuration": 720,
          "legPercent": 0.45,
          "naviInfo": [
            {
              "transportType": "2",
              "isCurrent": true,
              "lineName": "地铁2号线",
              "lineDirection": "积水潭方向",
              "lineBgColor": "#004B87",
              "lineTextColor": "#FFFFFF",
              "remainStations": 2,
              "on_station": {"stationName": "西直门"},
              "via_st_list": [
                {"name": "车公庄", "isTransferStation": false},
                {"name": "阜成门", "isTransferStation": false}
              ],
              "off_station": {
                "stationName": "复兴门",
                "isTransferStation": true,
                "coord": {"lat": 39.907, "lng": 116.356}
              }
            },
            {
              "transportType": "2",
              "isCurrent": false,
              "lineName": "地铁1号线",
              "lineDirection": "环球度假区方向",
              "lineBgColor": "#A4343A",
              "lineTextColor": "#FFFFFF",
              "on_station": {"stationName": "复兴门"},
              "off_station": {"stationName": "天安门东", "coord": {"lat": 39.9074, "lng": 116.4015}}
            }
          ]
        }
    """.trimIndent()

    val DEMO_WAITING: String = """
        {
          "status": "2",
          "entityId": "mukuisland-demo-wait",
          "destStation": "复兴门",
          "naviInfo": [
            {
              "transportType": "2",
              "isCurrent": true,
              "lineName": "地铁4号线",
              "lineDirection": "安河桥北方向",
              "lineBgColor": "#008C95",
              "lineTextColor": "#FFFFFF",
              "remainStations": 4,
              "on_station": {
                "stationName": "西单",
                "start_time": "05:30",
                "end_time": "23:15",
                "waitInfo": {
                  "realTime": [
                    {"mainTitle": "3分钟", "orderTiptext": "下一班", "lineName": "地铁4号线", "lineDirection": "安河桥北方向"},
                    {"mainTitle": "8分钟", "orderTiptext": "次班车", "lineName": "地铁4号线", "lineDirection": "安河桥北方向"}
                  ]
                }
              },
              "off_station": {"stationName": "动物园"}
            }
          ]
        }
    """.trimIndent()

    val DEMO_TRANSFER: String = """
        {
          "status": "6",
          "entityId": "mukuisland-demo-transfer",
          "destStation": "天安门东",
          "guideInfo": "站内换乘 1号线",
          "naviInfo": [
            {
              "transportType": "2",
              "isCurrent": true,
              "lineName": "地铁2号线",
              "lineBgColor": "#004B87",
              "remainStations": 0,
              "on_station": {"stationName": "西直门"},
              "via_st_list": [{"name": "车公庄"}],
              "off_station": {"stationName": "复兴门", "isTransferStation": true}
            },
            {
              "transportType": "2",
              "isCurrent": false,
              "lineName": "地铁1号线",
              "lineDirection": "环球度假区方向",
              "lineBgColor": "#A4343A",
              "on_station": {"stationName": "复兴门"},
              "via_st_list": [{"name": "西单"}],
              "off_station": {"stationName": "天安门东", "coord": {"lat": 39.9074, "lng": 116.4015}}
            }
          ]
        }
    """.trimIndent()

    val DEMO_ARRIVAL: String = """
        {
          "status": "7",
          "entityId": "mukuisland-demo-arrival",
          "destStation": "故宫博物院",
          "exitName": "B口",
          "naviInfo": [
            {
              "transportType": "2",
              "isCurrent": true,
              "lineName": "地铁1号线",
              "lineBgColor": "#A4343A",
              "remainStations": 0,
              "on_station": {"stationName": "复兴门"},
              "off_station": {
                "stationName": "天安门东",
                "coord": {"lat": 39.907463, "lng": 116.391652},
                "port_list": [{"name": "B口", "lat": 39.907463, "lng": 116.391652}]
              }
            }
          ]
        }
    """.trimIndent()

    val DEMO_WALK: String = """
        {
          "status": "",
          "entityId": "mukuisland-demo-walk",
          "originStation": "我的位置",
          "destStation": "天安门东",
          "naviInfo": [
            {
              "transportType": "0",
              "isCurrent": true,
              "walkingOrRideLength": "420",
              "walkingOrRideDuration": "360"
            },
            {
              "transportType": "2",
              "isCurrent": false,
              "lineName": "地铁1号线",
              "on_station": {"stationName": "天安门东(B口)"},
              "off_station": {"stationName": "国贸"}
            }
          ]
        }
    """.trimIndent()

    val DEMO_BUS_WAITING: String = """
        {
          "status": "2",
          "entityId": "mukuisland-demo-bus-wait",
          "destStation": "海赋长兴",
          "naviInfo": [
            {
              "transportType": "1",
              "isCurrent": true,
              "lineName": "56路",
              "lineDirection": "南湖汽车站方向",
              "lineBgColor": "#4A86FF",
              "lineTextColor": "#FFFFFF",
              "remainStations": 5,
              "intervalDesc": "首站发车约10分钟/趟",
              "on_station": {
                "stationName": "芙蓉桥",
                "start_time": "06:00",
                "end_time": "22:30",
                "waitInfo": {
                  "realTime": [
                    {"mainTitle": "3分钟", "orderTiptext": "距2站", "lineName": "56路", "lineDirection": "南湖汽车站方向"},
                    {"mainTitle": "8分钟", "orderTiptext": "距5站", "lineName": "56路", "lineDirection": "南湖汽车站方向"}
                  ]
                }
              },
              "off_station": {"stationName": "海赋长兴"}
            }
          ]
        }
    """.trimIndent()

    val DEMO_BUS_LAST_STOP: String = """
        {
          "status": "4",
          "entityId": "mukuisland-demo-bus-last",
          "destStation": "红桥中路中段",
          "endFootLength": "260",
          "naviInfo": [
            {
              "transportType": "1",
              "isCurrent": true,
              "lineName": "56路",
              "lineDirection": "南湖汽车站方向",
              "lineBgColor": "#4A86FF",
              "lineTextColor": "#FFFFFF",
              "remainStations": 1,
              "on_station": {"stationName": "芙蓉桥"},
              "via_st_list": [
                {"name": "三江国际丽城", "isTransferStation": false}
              ],
              "off_station": {"stationName": "海赋长兴"}
            },
            {
              "transportType": "0",
              "isCurrent": false,
              "walkingOrRideLength": "260",
              "walkingOrRideDuration": "210"
            }
          ]
        }
    """.trimIndent()
}
