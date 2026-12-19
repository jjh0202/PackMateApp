package com.example.packmateapp.model

// emoji: 곰돌이 옆에 쌓이는 짐 아이콘
enum class ItemCategory(val label: String, val emoji: String) {
    CLOTHES("의류", "👕"),
    TOILETRY("세면도구", "🧴"),
    ELECTRONICS("전자기기", "🔌"),
    DOCUMENT("서류", "📄"),
    MEDICINE("의약품", "💊"),
    ETC("기타", "📦");

    companion object {
        fun fromName(name: String): ItemCategory = entries.find { it.name == name } ?: ETC
    }
}
