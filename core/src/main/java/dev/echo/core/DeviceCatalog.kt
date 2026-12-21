package dev.echo.core

object DeviceCatalog {
    // Keep one literal entry per maker for relay allowlist generation.
    val models: Map<String, Set<String>> = mapOf(
        "GOOGLE" to setOf("PIXEL_6A", "PIXEL_7", "PIXEL_7_PRO", "PIXEL_7A", "PIXEL_8", "PIXEL_8_PRO", "PIXEL_8A", "PIXEL_9", "PIXEL_9_PRO", "PIXEL_9_PRO_XL", "PIXEL_9A"),
        "ONEPLUS" to setOf("ONEPLUS_A6000", "ONEPLUS_A6010", "GM1901", "GM1911", "HD1901", "IN2011", "IN2021", "KB2001", "LE2101", "LE2111", "LE2121", "AC2001", "DN2101", "CPH2381", "CPH2401", "CPH2447", "CPH2467", "CPH2487", "CPH2491", "CPH2569", "CPH2573", "CPH2585", "CPH2613", "CPH2619", "CPH2661", "CPH2649", "CPH2691"),
        "SAMSUNG" to setOf("SM-A146B", "SM-A156E", "SM-A356E", "SM-A546E", "SM-A556E", "SM-M146B", "SM-M346B", "SM-M356B", "SM-S901E", "SM-S911B", "SM-S916B", "SM-S918B", "SM-S921B", "SM-S926B", "SM-S928B", "SM-S931B", "SM-S938B"),
        "XIAOMI" to setOf("M2006C3LI", "M2101K6P", "M2101K7AI", "2201117TI", "22111317I", "23021RAAEI", "23124RN87I", "2312DRA50I", "2311DRK48I", "24069PC21I"),
        "REALME" to setOf("RMX3085", "RMX3195", "RMX3392", "RMX3686", "RMX3741", "RMX3750", "RMX3842", "RMX3867", "RMX3998"),
        "VIVO" to setOf("V2027", "V2141", "V2202", "V2230", "V2246", "V2303", "V2318", "V2327", "V2334", "I2202", "I2219", "I2307"),
        "OPPO" to setOf("CPH2239", "CPH2263", "CPH2357", "CPH2461", "CPH2531", "CPH2565", "CPH2599"),
        "MOTOROLA" to setOf("MOTO_G54_5G", "MOTO_G64_5G", "MOTO_G84_5G", "MOTOROLA_EDGE_40", "MOTOROLA_EDGE_50_FUSION", "MOTOROLA_EDGE_50_PRO"),
        "NOTHING" to setOf("A063", "A065", "A142", "A142P", "A059", "A059P"),
        "LAVA" to setOf("LXX501", "LXX504", "LXX503"),
    )

    fun lookup(manufacturer: String, model: String): Pair<String, String> {
        val maker = manufacturer.trim().uppercase()
        val allowed = models[maker] ?: return "OTHER" to "OTHER"
        val token = model.trim().uppercase().replace(' ', '_')
        return maker to (token.takeIf { it in allowed } ?: "OTHER")
    }
}
