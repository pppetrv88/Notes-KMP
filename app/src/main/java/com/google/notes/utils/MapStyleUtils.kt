package com.google.notes.utils

object MapStyleUtils {

    /**
     * Стиль для офлайн-тайлов. Слои добавляются только те, что реально есть в MBTiles.
     * Текстовых подписей нет — для них нужны glyphs, которых в MBTiles не бывает.
     */
    fun buildOfflineStyle(tileUrl: String, meta: MbtilesMetadata?): String {
        val available = meta?.vectorLayers.orEmpty()
        fun has(name: String) = available.isEmpty() || available.contains(name)

        val minZoom = meta?.minZoom ?: 0
        val maxZoom = meta?.maxZoom ?: 14

        val layers = mutableListOf<String>()

        layers += """{"id":"bg","type":"background","paint":{"background-color":"#f2efe9"}}"""

        if (has("landcover")) {
            layers += """
            {"id":"landcover","type":"fill","source":"omt","source-layer":"landcover",
             "paint":{"fill-color":["match",["get","class"],
                "wood","#c8dfa8","grass","#d6e8b8","farmland","#e6e2d0","#e0ddd2"],
                "fill-opacity":0.7}}
            """.trimIndent()
        }

        if (has("landuse")) {
            layers += """
            {"id":"landuse","type":"fill","source":"omt","source-layer":"landuse",
             "paint":{"fill-color":["match",["get","class"],
                "residential","#e8e4dc","industrial","#e2dcd4","commercial","#eadfd6","#e4e0d6"],
                "fill-opacity":0.8}}
            """.trimIndent()
        }

        if (has("park")) {
            layers += """
            {"id":"park","type":"fill","source":"omt","source-layer":"park",
             "paint":{"fill-color":"#c9e3a6","fill-opacity":0.6}}
            """.trimIndent()
        }

        if (has("water")) {
            layers += """
            {"id":"water","type":"fill","source":"omt","source-layer":"water",
             "paint":{"fill-color":"#a3ccff"}}
            """.trimIndent()
        }

        if (has("waterway")) {
            layers += """
            {"id":"waterway","type":"line","source":"omt","source-layer":"waterway",
             "paint":{"line-color":"#a3ccff",
                "line-width":["interpolate",["linear"],["zoom"],8,0.5,14,3]}}
            """.trimIndent()
        }

        if (has("building")) {
            layers += """
            {"id":"building","type":"fill","source":"omt","source-layer":"building","minzoom":13,
             "paint":{"fill-color":"#d8cfc4","fill-outline-color":"#c4b9ac"}}
            """.trimIndent()
        }

        if (has("transportation")) {
            layers += """
            {"id":"road-minor","type":"line","source":"omt","source-layer":"transportation","minzoom":12,
             "filter":["in",["get","class"],["literal",["minor","service","track","path","residential"]]],
             "paint":{"line-color":"#ffffff","line-width":["interpolate",["linear"],["zoom"],12,0.6,16,3]}}
            """.trimIndent()

            layers += """
            {"id":"road-secondary","type":"line","source":"omt","source-layer":"transportation","minzoom":9,
             "filter":["in",["get","class"],["literal",["secondary","tertiary"]]],
             "paint":{"line-color":"#fde293","line-width":["interpolate",["linear"],["zoom"],9,0.8,16,6]}}
            """.trimIndent()

            layers += """
            {"id":"road-primary","type":"line","source":"omt","source-layer":"transportation","minzoom":6,
             "filter":["in",["get","class"],["literal",["primary","trunk"]]],
             "paint":{"line-color":"#f6c66b","line-width":["interpolate",["linear"],["zoom"],6,0.7,16,8]}}
            """.trimIndent()

            layers += """
            {"id":"road-motorway","type":"line","source":"omt","source-layer":"transportation",
             "filter":["==",["get","class"],"motorway"],
             "paint":{"line-color":"#f0a35c","line-width":["interpolate",["linear"],["zoom"],5,0.8,16,10]}}
            """.trimIndent()

            layers += """
            {"id":"rail","type":"line","source":"omt","source-layer":"transportation",
             "filter":["in",["get","class"],["literal",["rail","transit"]]],
             "paint":{"line-color":"#b8b0a4","line-width":1.2,"line-dasharray":[3,2]}}
            """.trimIndent()
        }

        if (has("boundary")) {
            layers += """
            {"id":"boundary","type":"line","source":"omt","source-layer":"boundary",
             "paint":{"line-color":"#a08fb0","line-width":1.2,"line-dasharray":[3,2]}}
            """.trimIndent()
        }

        if (has("aeroway")) {
            layers += """
            {"id":"aeroway","type":"line","source":"omt","source-layer":"aeroway","minzoom":11,
             "paint":{"line-color":"#d5cdbf","line-width":2}}
            """.trimIndent()
        }

        return """
        {
          "version": 8,
          "name": "Offline",
          "sources": {
            "omt": {
              "type": "vector",
              "tiles": ["$tileUrl"],
              "minzoom": $minZoom,
              "maxzoom": $maxZoom
            }
          },
          "layers": [${layers.joinToString(",")}]
        }
        """.trimIndent()
    }

    fun getBasicStyleJson(tileSourceUrl: String): String =
        buildOfflineStyle(tileSourceUrl, null)
}