package com.retail.shelf.data.vision

import com.retail.shelf.domain.manager.TargetManager.Department

/**
 * Infers the current supermarket department from aisle signs (OCR) and surrounding products (YOLO/OCR/Barcode)
 * and generates concise tactical navigation hints without GPS.
 */
object DepartmentClassifier {

    data class DepartmentReading(
        val department: Department,
        val confidence: Float,
        val fromSign: Boolean,
    )

    private val SIGN_KEYWORDS: Map<Department, List<String>> = mapOf(
        Department.VEGETABLES to listOf("овощ", "фрукт", "зелен", "свеж", "салат", "produce"),
        Department.MEAT to listOf("мяс", "птиц", "говяд", "свин", "куриц", "фарш", "колбас", "meat"),
        Department.DAIRY to listOf("молоч", "молоко", "сыр", "кисломолоч", "творог", "йогурт", "сметан", "яйц", "dairy"),
        Department.BAKERY to listOf("выпеч", "хлеб", "пекар", "булоч", "кондитер", "bakery"),
        Department.GROCERY to listOf("бакале", "круп", "макарон", "спец", "приправ", "соус", "масл", "консерв", "чай", "кофе"),
        Department.DRINKS to listOf("напит", "вод", "сок", "газиров", "лимонад", "drinks"),
        Department.HARDWARE to listOf("хозтовар", "бытов", "хим", "уборк", "космет", "гигиен", "посуд"),
        Department.CHECKOUT to listOf("касс", "выход", "оплат", "терминал", "checkout", "exit"),
        Department.ENTRY to listOf("вход", "тележк", "корзин", "entrance"),
    )

    private val ITEM_KEYWORDS: Map<Department, List<String>> = mapOf(
        Department.VEGETABLES to listOf(
            "яблок", "apple", "банан", "banana", "апельсин", "orange", "морков", "carrot",
            "брокколи", "broccoli", "свёкл", "свекл", "капуст", "картоф", "лук", "помидор", "огур",
        ),
        Department.MEAT to listOf(
            "говяд", "свин", "филе", "стейк", "куриц", "индейк", "сосиск", "колбас", "хот-дог",
        ),
        Department.DAIRY to listOf(
            "молоко", "milk", "кефир", "сметан", "творог", "йогурт", "сыр", "сливоч", "простокваш", "домик",
        ),
        Department.BAKERY to listOf(
            "хлеб", "батон", "булк", "багет", "торт", "cake", "пончик", "donut", "круассан", "печень",
        ),
        Department.GROCERY to listOf(
            "соль", "перец", "приправ", "спец", "лавровый", "чеснок", "томатная паста", "греч", "рис", "макарон",
        ),
        Department.DRINKS to listOf(
            "бутылка", "bottle", "вода", "water", "кола", "cola", "сок", "juice", "лимонад", "чай", "кофе",
        ),
        Department.HARDWARE to listOf(
            "зубная щетка", "toothbrush", "шампунь", "мыло", "порошок", "гель", "губка", "салфет", "бумага", "моющее",
            "ножницы", "scissors", "миска", "bowl", "вилка", "fork", "нож", "knife", "ложка", "spoon",
        ),
    )

    fun classifyScene(
        ocrTexts: List<String>,
        objectLabels: List<String>,
    ): DepartmentReading? {
        if (ocrTexts.isEmpty() && objectLabels.isEmpty()) return null

        val scores = HashMap<Department, Float>()
        var bestFromSign = false

        val normalizedOcr = ocrTexts
            .flatMap { CyrillicOcrNormalizer.expandCandidates(it) }
            .map { PriceTagParser.normalizeForMatch(it) }
            .filter { it.length >= 3 }
            .distinct()
        val normalizedLabels = objectLabels
            .flatMap { CyrillicOcrNormalizer.expandCandidates(it) }
            .map { PriceTagParser.normalizeForMatch(it) }
            .filter { it.length >= 2 }
            .distinct()

        // 1. High-confidence match on aisle signage / headers
        for (text in normalizedOcr) {
            for ((dept, keys) in SIGN_KEYWORDS) {
                if (keys.any { k -> text.contains(k) }) {
                    val prev = scores[dept] ?: 0f
                    scores[dept] = prev + 2.5f
                    bestFromSign = true
                }
            }
        }

        // 2. Ambient product clustering from OCR labels + YOLO objects
        val allItems = normalizedOcr + normalizedLabels
        for (item in allItems) {
            for ((dept, keys) in ITEM_KEYWORDS) {
                if (keys.any { k -> item.contains(k) }) {
                    scores[dept] = (scores[dept] ?: 0f) + 1.0f
                }
            }
        }

        val top = scores.maxByOrNull { it.value } ?: return null
        if (top.value < 1.8f) return null

        val conf = (top.value / 5.0f).coerceIn(0.35f, 0.99f)
        return DepartmentReading(
            department = top.key,
            confidence = conf,
            fromSign = bestFromSign,
        )
    }

    fun buildTacticalGuidance(
        currentDept: Department?,
        neededDepts: Set<Department>,
        discoveredDepts: Set<Department>,
        isExtractionMode: Boolean,
        exitDistanceMeters: Float = 0f,
    ): String {
        if (isExtractionMode) {
            val meters = exitDistanceMeters.toInt().coerceAtLeast(1)
            return "ЭКСТРАКЦИЯ // НИТЬ АРИАДНЫ → $meters М К ВЫХОДУ"
        }

        val cleanNeeded = neededDepts.filter { it != Department.UNKNOWN && it != Department.ENTRY && it != Department.CHECKOUT }

        if (currentDept != null && currentDept in neededDepts) {
            return "ЗОНА: ${currentDept.titleRu} — ЦЕЛЬ ЗДЕСЬ, СКАНИРУЙТЕ ПОЛКУ"
        }

        val knownNeeded = cleanNeeded.firstOrNull { it in discoveredDepts }
        if (knownNeeded != null) {
            return "ОТДЕЛ ${knownNeeded.titleRu} УЖЕ НА КАРТЕ → СЛЕДУЙТЕ ПО СТРЕЛКЕ"
        }

        val neededSummary = cleanNeeded.take(2).joinToString(", ") { it.titleRu }.ifBlank { "ТОВАРЫ ПО СПИСКУ" }
        return if (currentDept != null && currentDept != Department.UNKNOWN) {
            "ЗОНА: ${currentDept.titleRu} (ЦЕЛЕЙ: 0) → НУЖНЫ: $neededSummary"
        } else {
            "РАЗВЕДКА МАРШРУТА → ИЩИТЕ: $neededSummary"
        }
    }
}
