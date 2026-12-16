package com.faldo.hsk_quest.data.remote

import com.faldo.hsk_quest.data.model.AllocateStatRequest
import com.faldo.hsk_quest.data.model.AllocateStatsBatchRequest
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.model.DailyClaimResponse
import com.faldo.hsk_quest.data.model.DailyStatusResponse
import com.faldo.hsk_quest.data.model.DevModeVerifyRequest
import com.faldo.hsk_quest.data.model.DevModeVerifyResponse
import com.faldo.hsk_quest.data.model.LoginRequest
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.model.PlayerProfileResponse
import com.faldo.hsk_quest.data.model.PlayerStats
import com.faldo.hsk_quest.data.model.RegisterRequest
import com.faldo.hsk_quest.data.model.RegisterResponse
import com.faldo.hsk_quest.data.model.TokenResponse
import com.faldo.hsk_quest.data.model.UpdateProfileRequest
import com.faldo.hsk_quest.data.model.WeeklyLeaderboardResponse
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Query

/**
 * Retrofit definition of the FastAPI "Brain Server" endpoints.
 */
interface ApiService {

    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<RegisterResponse>

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): Response<TokenResponse>

    @GET("api/player/me")
    suspend fun getMyProfile(): Response<Player>

    @PUT("api/player/profile")
    suspend fun updateProfile(@Body request: UpdateProfileRequest): Response<PlayerProfileResponse>

    @Multipart
    @POST("api/player/avatar")
    suspend fun uploadAvatar(@Part file: MultipartBody.Part): Response<PlayerProfileResponse>

    @DELETE("api/player/avatar")
    suspend fun deleteAvatar(): Response<PlayerProfileResponse>

    @POST("api/player/dev-mode/verify")
    suspend fun verifyDevMode(@Body body: DevModeVerifyRequest): Response<DevModeVerifyResponse>

    @POST("api/player/dev-mode/exit")
    suspend fun exitDevMode(): Response<DevModeVerifyResponse>

    @POST("api/player/allocate-stat")
    suspend fun allocateStat(@Body body: AllocateStatRequest): Response<PlayerStats>

    @POST("api/player/allocate-stats-batch")
    suspend fun allocateStatsBatch(@Body body: AllocateStatsBatchRequest): Response<PlayerStats>

    @GET("api/player/daily")
    suspend fun getDailyStatus(): Response<DailyStatusResponse>

    @POST("api/player/daily/claim")
    suspend fun claimDaily(): Response<DailyClaimResponse>

    @POST("api/battle/result")
    suspend fun submitBattleResult(@Body body: BattleResultRequest): Response<BattleResultResponse>

    @POST("api/battle/evaluate-sentence")
    suspend fun evaluateBossSentence(
        @Body body: com.faldo.hsk_quest.data.model.SentenceEvalRequest,
    ): Response<com.faldo.hsk_quest.data.model.SentenceEvalResponse>

    @GET("api/pet/active")
    suspend fun getActivePet(): Response<com.faldo.hsk_quest.data.model.PetItem?>

    @GET("api/pet/list")
    suspend fun getPets(): Response<com.faldo.hsk_quest.data.model.PetListResponse>

    @POST("api/pet/equip/{pet_id}")
    suspend fun equipPet(@retrofit2.http.Path("pet_id") petId: Int): Response<com.faldo.hsk_quest.data.model.PetItem>

    @POST("api/pet/interact/treasure-dive/start")
    suspend fun startTreasureDive(): Response<com.faldo.hsk_quest.data.model.TreasureDiveStateResponse>

    @POST("api/pet/interact/treasure-dive/pick")
    suspend fun pickTreasureChest(
        @Body body: com.faldo.hsk_quest.data.model.TreasureDivePickRequest,
    ): Response<com.faldo.hsk_quest.data.model.TreasureDiveStateResponse>

    @POST("api/pet/interact/treasure-dive/cashout")
    suspend fun cashoutTreasureDive(
        @Body body: com.faldo.hsk_quest.data.model.TreasureDiveCashoutRequest,
    ): Response<com.faldo.hsk_quest.data.model.TreasureDiveStateResponse>

    @POST("api/pet/interact/blackjack/start")
    suspend fun startBlackjack(): Response<com.faldo.hsk_quest.data.model.BlackjackStateResponse>

    @POST("api/pet/interact/blackjack/hit")
    suspend fun hitBlackjack(@Body body: com.faldo.hsk_quest.data.model.BlackjackActionRequest): Response<com.faldo.hsk_quest.data.model.BlackjackStateResponse>

    @POST("api/pet/interact/blackjack/stand")
    suspend fun standBlackjack(@Body body: com.faldo.hsk_quest.data.model.BlackjackActionRequest): Response<com.faldo.hsk_quest.data.model.BlackjackStateResponse>

    @POST("api/pet/feed")
    suspend fun feedPet(@Body body: com.faldo.hsk_quest.data.model.FeedPetRequest): Response<com.faldo.hsk_quest.data.model.FeedPetResponse>

    @GET("api/quest/daily")
    suspend fun getDailyQuests(): Response<com.faldo.hsk_quest.data.model.DailyQuestListResponse>

    @POST("api/quest/claim/{quest_key}")
    suspend fun claimDailyQuest(@retrofit2.http.Path("quest_key") questKey: String): Response<com.faldo.hsk_quest.data.model.ClaimQuestResponse>

    @POST("api/quest/claim-all")
    suspend fun claimAllDailyQuests(): Response<com.faldo.hsk_quest.data.model.ClaimQuestResponse>

    @GET("api/gacha/rates")
    suspend fun getGachaRates(): Response<com.faldo.hsk_quest.data.model.GachaRatesResponse>

    @POST("api/gacha/pull")
    suspend fun pullGacha(): Response<com.faldo.hsk_quest.data.model.GachaPullResponse>

    @POST("api/gacha/pull-10")
    suspend fun pullTenGacha(): Response<com.faldo.hsk_quest.data.model.GachaMultiPullResponse>

    @GET("api/shop/catalog")
    suspend fun getShopCatalog(): Response<com.faldo.hsk_quest.data.model.ShopCatalogResponse>

    @POST("api/shop/buy")
    suspend fun buyShopItem(@Body body: com.faldo.hsk_quest.data.model.BuyItemRequest): Response<com.faldo.hsk_quest.data.model.BuyItemResponse>

    @POST("api/shop/buy-batch")
    suspend fun buyShopItemsBatch(@Body body: com.faldo.hsk_quest.data.model.BuyBatchRequest): Response<com.faldo.hsk_quest.data.model.BuyBatchResponse>

    @GET("api/shop/inventory")
    suspend fun getInventory(): Response<com.faldo.hsk_quest.data.model.InventoryListResponse>

    @POST("api/shop/use")
    suspend fun useItem(@Body body: com.faldo.hsk_quest.data.model.UseItemRequest): Response<com.faldo.hsk_quest.data.model.UseItemResponse>

    @POST("api/pet/interact/blackjack/settle")
    suspend fun settleBlackjack(
        @Body body: com.faldo.hsk_quest.data.model.BlackjackSettleRequest,
    ): Response<com.faldo.hsk_quest.data.model.BlackjackStateResponse>

    @POST("api/pet/interact/treasure-dive/settle")
    suspend fun settleTreasureDive(
        @Body body: com.faldo.hsk_quest.data.model.TreasureDiveSettleRequest,
    ): Response<com.faldo.hsk_quest.data.model.TreasureDiveStateResponse>

    @GET("api/leaderboard/weekly")
    suspend fun getWeeklyLeaderboard(
        @Query("league") league: String? = null,
    ): Response<WeeklyLeaderboardResponse>

    @POST("api/translate/text")
    suspend fun translateText(
        @Body body: com.faldo.hsk_quest.data.model.TextTranslateRequest,
    ): Response<com.faldo.hsk_quest.data.model.TranslateResponse>

    @POST("api/translate/voice")
    suspend fun translateVoice(
        @Body body: com.faldo.hsk_quest.data.model.VoiceTranslateRequest,
    ): Response<com.faldo.hsk_quest.data.model.TranslateResponse>
}
