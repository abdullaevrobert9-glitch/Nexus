p = "app/src/main/java/com/nikeboss/messenger/network/ApiService.kt"
s = open(p, encoding="utf-8").read()

def rep(old, new):
    global s
    assert s.count(old) == 1, "НЕ НАЙДЕНО: " + old[:70]
    s = s.replace(old, new)

rep('    @SerializedName("reply_to_id") val replyToId: Int? = null\n)',
'''    @SerializedName("reply_to_id") val replyToId: Int? = null,
    @SerializedName("msg_type") val msgType: String? = null,
    @SerializedName("file_url") val fileUrl: String? = null,
    @SerializedName("file_name") val fileName: String? = null,
    @SerializedName("file_size") val fileSize: Long? = null
)''')

rep('data class MessageData(', '''data class UploadFileResponse(
    @SerializedName("ok") val ok: Boolean,
    @SerializedName("url") val url: String?,
    @SerializedName("name") val name: String?,
    @SerializedName("size") val size: Long?,
    @SerializedName("type") val type: String?,
    @SerializedName("error") val error: String?
)

data class MessageData(''')

rep('    @POST("/api/password")', '''    @Multipart
    @POST("/api/upload")
    fun uploadFile(
        @Header("Authorization") auth: String,
        @Part file: MultipartBody.Part
    ): Call<UploadFileResponse>

    @POST("/api/password")''')

open(p, "w", encoding="utf-8").write(s)
print("OK: ApiService.kt обновлён")
