package com.bluetech.smartcharge.data

data class EvVehicleProfile(
    val id: String,
    val brandAndModel: String,
    val shortName: String,
    val exteriorColorName: String,
    val batteryCapacityKwh: Double,
    val kmPerKwh: Double,
    val maxDcPowerKw: Int,
    val wikiSummaryUrl: String,
    val photoUrls: List<String>
)

object BluetechCatalog {

    val vehicles = listOf(
        EvVehicleProfile(
            id = "togg_t10x",
            brandAndModel = "Togg T10X V2 Uzun Menzil",
            shortName = "Togg T10X V2",
            exteriorColorName = "C-SUV Elektrikli",
            batteryCapacityKwh = 88.5,
            kmPerKwh = 5.9,
            maxDcPowerKw = 180,
            wikiSummaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/Togg_T10X",
            photoUrls = listOf(
                "https://commons.wikimedia.org/wiki/Special:FilePath/Togg_T10X_IAA_2025_DSC_1648.jpg?width=960",
                "https://commons.wikimedia.org/wiki/Special:FilePath/Togg_T10X.jpg?width=960"
            )
        ),
        EvVehicleProfile(
            id = "tesla_my",
            brandAndModel = "Tesla Model Y Long Range",
            shortName = "Tesla Model Y LR",
            exteriorColorName = "D-SUV Fastback",
            batteryCapacityKwh = 75.0,
            kmPerKwh = 6.6,
            maxDcPowerKw = 250,
            wikiSummaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/Tesla_Model_Y",
            photoUrls = listOf(
                "https://commons.wikimedia.org/wiki/Special:FilePath/2020_Tesla_Model_Y,_front_8.1.20.jpg?width=960",
                "https://commons.wikimedia.org/wiki/Special:FilePath/Tesla_Model_Y.jpg?width=960"
            )
        ),
        EvVehicleProfile(
            id = "megane_etech",
            brandAndModel = "Renault Megane E-Tech",
            shortName = "Megane E-Tech",
            exteriorColorName = "C-Crossover Elektrikli",
            batteryCapacityKwh = 60.0,
            kmPerKwh = 6.4,
            maxDcPowerKw = 130,
            wikiSummaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/Renault_Megane_E-Tech_Electric",
            photoUrls = listOf(
                "https://commons.wikimedia.org/wiki/Special:FilePath/Renault_Megane_E-Tech_1X7A6018.jpg?width=960",
                "https://commons.wikimedia.org/wiki/Special:FilePath/2022_Renault_Megane_E-Tech_Techno_EV_Front.jpg?width=960"
            )
        )
    )
}
