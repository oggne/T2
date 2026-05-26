package com.retail.shelf.data.vision

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LabelProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var labels: List<String>? = null

    fun labelFor(classIndex: Int): String {
        ensureLoaded()
        val list = labels ?: return FALLBACK_LABELS.getOrElse(classIndex) { "объект_$classIndex" }
        return if (list.isEmpty()) {
            FALLBACK_LABELS.getOrElse(classIndex) { "объект_$classIndex" }
        } else {
            list.getOrElse(classIndex) { FALLBACK_LABELS.getOrElse(classIndex) { "объект_$classIndex" } }
        }
    }

    private fun ensureLoaded() {
        if (labels != null) return
        labels = runCatching {
            context.assets.open(ModelAssetPaths.COCO_LABELS).bufferedReader().readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }.getOrElse { emptyList() }
    }

    companion object {
        /** Встроенные русские метки COCO (80 классов) — используются как fallback */
        val FALLBACK_LABELS = listOf(
            "человек",        // 0
            "велосипед",      // 1
            "автомобиль",     // 2
            "мотоцикл",       // 3
            "самолет",        // 4
            "автобус",        // 5
            "поезд",          // 6
            "грузовик",       // 7
            "лодка",          // 8
            "светофор",       // 9
            "гидрант",        // 10
            "знак стоп",      // 11
            "парк.счетчик",   // 12
            "скамейка",       // 13
            "птица",          // 14
            "кошка",          // 15
            "собака",         // 16
            "лошадь",         // 17
            "овца",           // 18
            "корова",         // 19
            "слон",           // 20
            "медведь",        // 21
            "зебра",          // 22
            "жираф",          // 23
            "рюкзак",         // 24
            "зонт",           // 25
            "сумка",          // 26
            "галстук",        // 27
            "чемодан",        // 28
            "фрисби",         // 29
            "лыжи",           // 30
            "сноуборд",       // 31
            "мяч",            // 32
            "воздушный змей", // 33
            "бита",           // 34
            "перчатка",       // 35
            "скейтборд",      // 36
            "сёрфинг",        // 37
            "ракетка",        // 38
            "бутылка",        // 39
            "бокал",          // 40
            "кружка",         // 41
            "вилка",          // 42
            "нож",            // 43
            "ложка",          // 44
            "миска",          // 45
            "банан",          // 46
            "яблоко",         // 47
            "сэндвич",        // 48
            "апельсин",       // 49
            "брокколи",       // 50
            "морковь",        // 51
            "хот-дог",        // 52
            "пицца",          // 53
            "пончик",         // 54
            "торт",           // 55
            "стул",           // 56
            "диван",          // 57
            "растение",       // 58
            "кровать",        // 59
            "стол",           // 60
            "туалет",         // 61
            "телевизор",      // 62
            "ноутбук",        // 63
            "мышь",           // 64
            "пульт",          // 65
            "клавиатура",     // 66
            "телефон",        // 67
            "микроволновка",  // 68
            "духовка",        // 69
            "тостер",         // 70
            "раковина",       // 71
            "холодильник",    // 72
            "книга",          // 73
            "часы",           // 74
            "ваза",           // 75
            "ножницы",        // 76
            "плюшевый мишка", // 77
            "фен",            // 78
            "зубная щетка",   // 79
        )
    }
}
