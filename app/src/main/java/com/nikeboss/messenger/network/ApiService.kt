package com.nikeboss.messenger.network

import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

data class UserData(
    @SerializedName("id") val id: Int,
    @SerializedName("username") val username: String,
    @SerializedName("nickname") val nickname: String,
    @SerializedName("avatar") val avatar: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    @SerializedName("last_seen") val lastSeen: String? = null
)

data class AuthResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("token") val token: String?,
    @SerializedName("user") val user: UserData?,
    @SerializedName("error") val error: String?
)

data class FindResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("user") val user: UserData?,
    @SerializedName("error") val error: String?
)

data class SimpleResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("error") val error: String?
)

data class UploadResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("avatar_url") val avatarUrl: String?,
    @SerializedName("error") val error: String?
)

data class UploadFileResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("url") val url: String?,
    @SerializedName("name") val name: String?,
    @SerializedName("type") val type: String?,
    @SerializedName("error") val error: String?
)

data class MessageData(
    @SerializedName("id") val id: Int,
    @SerializedName("text") val text: String,
    @SerializedName("username") val username: String,
    @SerializedName("nickname") val nickname: String,
    @SerializedName("avatar") val avatar: String? = null,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    @SerializedName("reply_to_id") val replyToId: Int? = null,
    @SerializedName("msg_type") val msgType: String? = null,
    @SerializedName("file_url") val fileUrl: String? = null,
    @SerializedName("file_name") val fileName: String? = null
)

data class MessagesResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("messages") val messages: List<MessageData>?
)

data class DialogData(
    @SerializedName("id") val id: Int,
    @SerializedName("user") val user: UserData,
    @SerializedName("last_text") val lastText: String? = null
)

data class DialogResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("dialog") val dialog: DialogData?,
    @SerializedName("error") val error: String?
)

data class DialogsResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("dialogs") val dialogs: List<DialogData>?,
    @SerializedName("error") val error: String?
)

data class ChannelResponse(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,
    @SerializedName("description") val description: String,
    @SerializedName("icon") val icon: String?,
    @SerializedName("invite_code") val inviteCode: String?,
    @SerializedName("is_private") val isPrivate: Int,
    @SerializedName("owner_id") val ownerId: Int? = null
)

data class CreateChannelResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("channel") val channel: ChannelResponse?,
    @SerializedName("error") val error: String?
)

data class ChannelsResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("channels") val channels: List<ChannelResponse>?,
    @SerializedName("error") val error: String?
)

data class ChannelInfo(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,
    @SerializedName("description") val description: String,
    @SerializedName("icon") val icon: String?,
    @SerializedName("owner_id") val ownerId: Int?,
    @SerializedName("invite_code") val inviteCode: String?,
    @SerializedName("is_private") val isPrivate: Int,
    @SerializedName("members_count") val membersCount: Int
)

data class ChannelInfoResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("channel") val channel: ChannelInfo?,
    @SerializedName("error") val error: String?
)

data class SearchMessageData(
    @SerializedName("id") val id: Int,
    @SerializedName("text") val text: String,
    @SerializedName("username") val username: String,
    @SerializedName("nickname") val nickname: String,
    @SerializedName("channel_id") val channelId: Int,
    @SerializedName("channel_name") val channelName: String
)

data class SearchMessagesResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("messages") val messages: List<SearchMessageData>?,
    @SerializedName("error") val error: String?
)

data class JoinResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("channel_id") val channelId: Int?,
    @SerializedName("error") val error: String?
)

interface ApiService {
    @POST("/api/register")
    fun register(@Body body: RequestBody): Call<AuthResponse>

    @POST("/api/login")
    fun login(@Body body: RequestBody): Call<AuthResponse>

    @GET("/api/me")
    fun getMe(@Header("Authorization") auth: String): Call<FindResponse>

    @POST("/api/profile")
    fun updateProfile(@Header("Authorization") auth: String, @Body body: RequestBody): Call<FindResponse>

    @Multipart
    @POST("/api/upload_avatar")
    fun uploadAvatar(
        @Header("Authorization") auth: String,
        @Part file: MultipartBody.Part
    ): Call<UploadResponse>

    @Multipart
    @POST("/api/upload")
    fun uploadFile(
        @Header("Authorization") auth: String,
        @Part file: MultipartBody.Part
    ): Call<UploadFileResponse>

    @POST("/api/password")
    fun changePassword(@Header("Authorization") auth: String, @Body body: RequestBody): Call<SimpleResponse>

    @GET("/api/find")
    fun findUser(@Query("id") id: String): Call<FindResponse>

    @GET("/api/find/channels")
    fun findChannels(@Header("Authorization") auth: String, @Query("q") query: String?, @Query("code") code: String?): Call<ChannelsResponse>

    @GET("/api/find/messages")
    fun findMessages(@Header("Authorization") auth: String, @Query("q") query: String): Call<SearchMessagesResponse>

    @POST("/api/channels/join")
    fun joinChannel(@Header("Authorization") auth: String, @Body body: RequestBody): Call<JoinResponse>

    @POST("/api/channels/create")
    fun createChannel(@Header("Authorization") auth: String, @Body body: RequestBody): Call<CreateChannelResponse>

    @GET("/api/channels/{channelId}/messages")
    fun getChannelMessages(@Path("channelId") channelId: Int): Call<MessagesResponse>

    @POST("/api/channels/{channelId}/messages")
    fun sendMessage(
        @Path("channelId") channelId: Int,
        @Header("Authorization") auth: String,
        @Body body: RequestBody
    ): Call<Unit>

    @GET("/api/channels/{channelId}/info")
    fun getChannelInfo(
        @Header("Authorization") auth: String,
        @Path("channelId") channelId: Int
    ): Call<ChannelInfoResponse>

    @POST("/api/channels/{channelId}/update")
    fun updateChannel(
        @Header("Authorization") auth: String,
        @Path("channelId") channelId: Int,
        @Body body: RequestBody
    ): Call<SimpleResponse>

    @POST("/api/channels/{channelId}/delete")
    fun deleteChannel(
        @Header("Authorization") auth: String,
        @Path("channelId") channelId: Int
    ): Call<SimpleResponse>

    @POST("/api/channels/{channelId}/admins")
    fun addChannelAdmin(
        @Header("Authorization") auth: String,
        @Path("channelId") channelId: Int,
        @Body body: RequestBody
    ): Call<SimpleResponse>

    @POST("/api/dialogs")
    fun openDialog(@Header("Authorization") auth: String, @Body body: RequestBody): Call<DialogResponse>

    @GET("/api/dialogs")
    fun getDialogs(@Header("Authorization") auth: String): Call<DialogsResponse>

    @GET("/api/dialogs/{dialogId}/messages")
    fun getDialogMessages(@Header("Authorization") auth: String, @Path("dialogId") dialogId: Int): Call<MessagesResponse>
}
