package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

data class AllocateStatRequest(
    @SerializedName("stat_name") val statName: String,
)

data class AllocateStatsBatchRequest(
    @SerializedName("stat_str") val statStr: Int = 0,
    @SerializedName("stat_dex") val statDex: Int = 0,
    @SerializedName("stat_def") val statDef: Int = 0,
    @SerializedName("stat_vit") val statVit: Int = 0,
)
