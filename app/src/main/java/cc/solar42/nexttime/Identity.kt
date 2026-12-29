package cc.solar42.nexttime

import org.json.JSONObject

// The local display name is independent of the anonymous-by-default package author.
internal val JSONObject.displayName get() = optString("nickname").ifBlank { "听歌的人" }
internal val avatarChoices = listOf("🌿","🌙","🌷","🎧","🐱","😺","😽","🐈","😊","🥰","😎","🤗","🐶","🐰","🐼","🦊","🐻","🐧","🦋","🌻","🍀","⭐","🌈","🎵","❤️")
internal val JSONObject.avatarEmoji get() = optString("avatarEmoji").takeIf { it in avatarChoices } ?: avatarChoices.first()
internal fun Journal.withEmoji(emoji:String) = configure {
    require(emoji in avatarChoices)
    remove("avatar")
    put("avatarEmoji",emoji)
}
