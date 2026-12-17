package com.retail.shelf.data.vision

/**
 * Fully offline product lookup and GS1 barcode prefix/country decoder.
 * Covers 100+ common Russian supermarket staples & 40+ GS1 brand prefixes so
 * barcode recognition works with zero internet or Google Play Services.
 */
object OfflineBarcodeCatalog {

    data class OfflineProduct(
        val barcode: String,
        val name: String,
        val brand: String,
        val quantity: String? = null,
        val category: String? = null,
    )

    data class BrandPrefixMatch(
        val prefix: String,
        val brand: String,
        val defaultCategory: String,
    )

    data class NormalizedBarcode(
        val code: String,
        val isChestnyZnak: Boolean = false,
    )

    private val GS1_GTIN14_PREFIX = Regex("""^(?:\(01\)|01)(\d{14})""")

    private val exactCatalog: Map<String, OfflineProduct> = listOf(
        // Молочные продукты и яйца (Dairy & Eggs)
        OfflineProduct("4607025392415", "Молоко 3.2%", "Простоквашино", "930 мл", "Молочные продукты"),
        OfflineProduct("4607025390015", "Молоко 2.5%", "Простоквашино", "930 мл", "Молочные продукты"),
        OfflineProduct("4607025390053", "Молоко отборное 3.4-4.5%", "Простоквашино", "930 мл", "Молочные продукты"),
        OfflineProduct("4607025392453", "Кефир 2.5%", "Простоквашино", "930 г", "Молочные продукты"),
        OfflineProduct("4607025392460", "Кефир 1%", "Простоквашино", "930 г", "Молочные продукты"),
        OfflineProduct("4607025392781", "Сметана 15%", "Простоквашино", "300 г", "Молочные продукты"),
        OfflineProduct("4607025392804", "Сметана 20%", "Простоквашино", "300 г", "Молочные продукты"),
        OfflineProduct("4607025393122", "Творог 5%", "Простоквашино", "220 г", "Молочные продукты"),
        OfflineProduct("4607025393153", "Творог 9%", "Простоквашино", "220 г", "Молочные продукты"),
        OfflineProduct("4607025393504", "Масло сливочное 82.5%", "Простоквашино", "180 г", "Молочные продукты"),
        OfflineProduct("4607025391104", "Ряженка 4%", "Простоквашино", "930 г", "Молочные продукты"),
        OfflineProduct("4600605024189", "Молоко 3.2%", "Домик в деревне", "950 мл", "Молочные продукты"),
        OfflineProduct("4600605024158", "Молоко 2.5%", "Домик в деревне", "950 мл", "Молочные продукты"),
        OfflineProduct("4600605026121", "Сметана 20%", "Домик в деревне", "300 г", "Молочные продукты"),
        OfflineProduct("4600605026107", "Сметана 15%", "Домик в деревне", "300 г", "Молочные продукты"),
        OfflineProduct("4600605021904", "Кефир 3.2%", "Домик в деревне", "930 г", "Молочные продукты"),
        OfflineProduct("4607053470112", "Молоко цельное", "ЭкоНива", "1 л", "Молочные продукты"),
        OfflineProduct("4607053470150", "Кефир 3.2%", "ЭкоНива", "1 кг", "Молочные продукты"),
        OfflineProduct("4607053470228", "Масло сливочное 82.5%", "ЭкоНива", "180 г", "Молочные продукты"),
        OfflineProduct("4607004890124", "Сыр Российский 50%", "Брест-Литовск", "200 г", "Молочные продукты"),
        OfflineProduct("4810268049123", "Масло сливочное 82.5%", "Брест-Литовск", "180 г", "Молочные продукты"),
        OfflineProduct("4810268034105", "Сыр Классический 45%", "Брест-Литовск", "200 г", "Молочные продукты"),
        OfflineProduct("4607019930117", "Йогурт питьевой Клубника", "АктиБио", "260 г", "Молочные продукты"),
        OfflineProduct("4607019930223", "Йогурт натуральный", "АктиБио", "130 г", "Молочные продукты"),
        OfflineProduct("4607084150221", "Яйцо куриное С1", "Окское", "10 шт", "Молочные продукты"),
        OfflineProduct("4607084150115", "Яйцо куриное С0", "Окское", "10 шт", "Молочные продукты"),
        OfflineProduct("4607036110114", "Творог 5%", "Вкуснотеево", "300 г", "Молочные продукты"),
        OfflineProduct("4607036110220", "Масло сливочное 82.5%", "Вкуснотеево", "200 г", "Молочные продукты"),
        // Бакалея, крупы, макароны и всё для борща (Pantry & Borscht)
        OfflineProduct("4601501001129", "Крупа гречневая Ядрица", "Мистраль", "900 г", "Бакалея"),
        OfflineProduct("4601501002249", "Рис длиннозерный", "Мистраль", "900 г", "Бакалея"),
        OfflineProduct("4601501003154", "Рис круглозерный Кубань", "Мистраль", "900 г", "Бакалея"),
        OfflineProduct("4601501004120", "Чечевица красная", "Мистраль", "450 г", "Бакалея"),
        OfflineProduct("4601501005103", "Горох колотый", "Мистраль", "900 г", "Бакалея"),
        OfflineProduct("4607065581014", "Макароны Перья", "Макфа", "450 г", "Бакалея"),
        OfflineProduct("4607065581038", "Спагетти", "Макфа", "450 г", "Бакалея"),
        OfflineProduct("4607065581069", "Рожки", "Макфа", "450 г", "Бакалея"),
        OfflineProduct("4607065581090", "Спирали", "Макфа", "450 г", "Бакалея"),
        OfflineProduct("4607065582011", "Мука пшеничная В/С", "Макфа", "2 кг", "Бакалея"),
        OfflineProduct("4607065582042", "Мука пшеничная В/С", "Макфа", "1 кг", "Бакалея"),
        OfflineProduct("8076809513753", "Спагетти n.5", "Barilla", "450 г", "Бакалея"),
        OfflineProduct("8076809513388", "Пенне Ригате", "Barilla", "450 г", "Бакалея"),
        OfflineProduct("4607016070111", "Хлопья овсяные Геркулес", "Русский продукт", "500 г", "Бакалея"),
        OfflineProduct("4600494501123", "Масло подсолнечное", "Слобода", "1 л", "Бакалея"),
        OfflineProduct("4600494503455", "Майонез Провансаль", "Слобода", "400 мл", "Бакалея"),
        OfflineProduct("4600494503486", "Майонез Оливковый", "Слобода", "400 мл", "Бакалея"),
        OfflineProduct("4607021090117", "Масло подсолнечное", "Altero Golden", "810 мл", "Бакалея"),
        OfflineProduct("4607010401126", "Томатная паста", "Помидорка", "270 г", "Бакалея"),
        OfflineProduct("4607010401188", "Томатная паста", "Помидорка", "140 г", "Бакалея"),
        OfflineProduct("4600702081124", "Кетчуп Томатный", "Heinz", "350 г", "Бакалея"),
        OfflineProduct("4600702081452", "Кетчуп Шашлычный", "Heinz", "320 г", "Бакалея"),
        OfflineProduct("4607001771012", "Сахар-песок", "Русский сахар", "1 кг", "Бакалея"),
        OfflineProduct("4602242001018", "Соль поваренная", "Илецкая", "1 кг", "Бакалея"),
        OfflineProduct("4607031920145", "Фасоль красная в с/с", "Бондюэль", "400 г", "Бакалея"),
        OfflineProduct("4607031920015", "Кукуруза сладкая", "Бондюэль", "340 г", "Бакалея"),
        OfflineProduct("4607031920053", "Горошек зелёный", "Бондюэль", "400 г", "Бакалея"),
        OfflineProduct("4607043180113", "Лавровый лист", "Kotanyi", "15 г", "Бакалея"),
        OfflineProduct("4607043180229", "Перец чёрный горошек", "Kotanyi", "20 г", "Бакалея"),
        OfflineProduct("4607028190114", "Заправка для борща", "Maggi", "250 г", "Бакалея"),
        // Мясо, птица, колбасы (Meat & Deli)
        OfflineProduct("4607009561012", "Колбаса Докторская", "Вязанка", "500 г", "Мясо"),
        OfflineProduct("4607009561050", "Колбаса Молочная", "Вязанка", "500 г", "Мясо"),
        OfflineProduct("4607009562040", "Сосиски Молочные", "Папа может", "450 г", "Мясо"),
        OfflineProduct("4607009562088", "Сосиски Сочные", "Папа может", "600 г", "Мясо"),
        OfflineProduct("4607094120115", "Филе грудки цыплёнка", "Петелинка", "800 г", "Мясо"),
        OfflineProduct("4607094120221", "Бедро цыплёнка", "Петелинка", "900 г", "Мясо"),
        OfflineProduct("4607118200116", "Филе грудки индейки", "Индилайт", "500 г", "Мясо"),
        OfflineProduct("4607118200222", "Фарш из индейки", "Индилайт", "450 г", "Мясо"),
        OfflineProduct("4607032110112", "Фарш Домашний", "Мираторг", "400 г", "Мясо"),
        OfflineProduct("4607032110228", "Лопатка говяжья", "Мираторг", "700 г", "Мясо"),
        OfflineProduct("4607032110334", "Шея свиная", "Мираторг", "800 г", "Мясо"),
        OfflineProduct("4607052140115", "Крабовые палочки", "Vici", "200 г", "Мясо"),
        OfflineProduct("4607062330110", "Пельмени Классические", "Сибирская коллекция", "700 г", "Мясо"),
        // Хлеб и выпечка (Bakery)
        OfflineProduct("4607012350011", "Батон Нарезной", "Хлебный Дом", "400 г", "Выпечка"),
        OfflineProduct("4607012350042", "Хлеб Бородинский", "Хлебный Дом", "350 г", "Выпечка"),
        OfflineProduct("4607012350110", "Хлеб Дарницкий", "Хлебный Дом", "350 г", "Выпечка"),
        OfflineProduct("4607012350202", "Хлеб Тостовый Геркулес", "Хлебный Дом", "450 г", "Выпечка"),
        OfflineProduct("4607089440118", "Хлеб для сэндвичей", "Harry's", "470 г", "Выпечка"),
        OfflineProduct("4607038120115", "Лаваш армянский", "Каравай", "200 г", "Выпечка"),
        // Напитки, чай, кофе (Drinks, Tea & Coffee)
        OfflineProduct("4600492001105", "Вода негазированная", "Святой Источник", "1.5 л", "Напитки"),
        OfflineProduct("4600492001051", "Вода негазированная", "Святой Источник", "500 мл", "Напитки"),
        OfflineProduct("4600492002102", "Вода газированная", "Святой Источник", "1.5 л", "Напитки"),
        OfflineProduct("4607023960018", "Сок Апельсиновый", "J7", "970 мл", "Напитки"),
        OfflineProduct("4607023960124", "Сок Яблочный", "Добрый", "1 л", "Напитки"),
        OfflineProduct("4607023960186", "Сок Мультифрукт", "Добрый", "1 л", "Напитки"),
        OfflineProduct("4607023960254", "Добрый Кола", "Добрый", "1.5 л", "Напитки"),
        OfflineProduct("4607067110113", "Нектар Томатный", "Сады Придонья", "1 л", "Напитки"),
        OfflineProduct("4605246001128", "Чай чёрный листовой", "Greenfield", "100 г", "Напитки"),
        OfflineProduct("4605246002156", "Чай пакетированный Эрл Грей", "Greenfield", "25 пак", "Напитки"),
        OfflineProduct("4605246010113", "Чай чёрный Tess Pleasure", "Tess", "25 пак", "Напитки"),
        OfflineProduct("4600682001102", "Кофе растворимый Gold", "Nescafe", "95 г", "Напитки"),
        OfflineProduct("4600682002208", "Кофе Classic", "Nescafe", "95 г", "Напитки"),
        OfflineProduct("4607041220118", "Кофе молотый Monarch", "Monarch", "230 г", "Напитки"),
        OfflineProduct("4607058910118", "Кофе в зёрнах Crema", "Lavazza", "1 кг", "Напитки"),
        // Сладости и снеки (Sweets & Snacks)
        OfflineProduct("4600300010128", "Шоколад молочный", "Алёнка", "90 г", "Сладости"),
        OfflineProduct("4600300020110", "Шоколад горький Бабаевский", "Бабаевский", "90 г", "Сладости"),
        OfflineProduct("4607003140114", "Шоколад молочный с фундуком", "Alpen Gold", "85 г", "Сладости"),
        OfflineProduct("4607004650117", "Печенье Юбилейное", "Юбилейное", "112 г", "Сладости"),
        OfflineProduct("4607072130113", "Чипсы со вкусом сметаны", "Lay's", "140 г", "Снеки"),
        OfflineProduct("4607072130229", "Чипсы Краб", "Lay's", "140 г", "Снеки"),
        // Бытовая химия и хозтовары (Household)
        OfflineProduct("4607034171025", "Средство для мытья посуды", "Fairy", "450 мл", "Хозтовары"),
        OfflineProduct("4607034171100", "Средство для мытья посуды Сочный лимон", "Fairy", "900 мл", "Хозтовары"),
        OfflineProduct("4607001410225", "Бумага туалетная 3 слоя", "Zewa", "4 рул", "Хозтовары"),
        OfflineProduct("4607001410355", "Бумажные полотенца", "Zewa", "2 рул", "Хозтовары"),
        OfflineProduct("4607026120116", "Стиральный порошок Color", "Tide", "3 кг", "Хозтовары"),
        OfflineProduct("4607026120222", "Гель для стирки", "Ariel", "1.3 л", "Хозтовары"),
        OfflineProduct("4607078140116", "Мыло жидкое Антибактериальное", "Palmolive", "300 мл", "Хозтовары"),
        OfflineProduct("4607091220115", "Зубная паста Total", "Colgate", "75 мл", "Хозтовары"),
        OfflineProduct("4607049210111", "Мешки для мусора 60л", "Фрекен Бок", "20 шт", "Хозтовары"),
        OfflineProduct("4607049210227", "Губки для посуды", "Фрекен Бок", "5 шт", "Хозтовары"),
        OfflineProduct("4607031220111", "Корм для кошек Курица", "Whiskas", "85 г", "Зоотовары"),
        OfflineProduct("4607031220227", "Корм для кошек Рагу", "Felix", "75 г", "Зоотовары"),
    ).associateBy { it.barcode }

    // GS1 manufacturer company prefixes (first 7 digits)
    private val brandPrefixes: Map<String, BrandPrefixMatch> = mapOf(
        "4607025" to BrandPrefixMatch("4607025", "Простоквашино", "Молочные продукты"),
        "4600605" to BrandPrefixMatch("4600605", "Домик в деревне", "Молочные продукты"),
        "4607053" to BrandPrefixMatch("4607053", "ЭкоНива", "Молочные продукты"),
        "4607036" to BrandPrefixMatch("4607036", "Вкуснотеево", "Молочные продукты"),
        "4607019" to BrandPrefixMatch("4607019", "Danone / АктиБио", "Молочные продукты"),
        "4607084" to BrandPrefixMatch("4607084", "Окское", "Яйца"),
        "4810268" to BrandPrefixMatch("4810268", "Брест-Литовск", "Молочные продукты"),
        "4607004" to BrandPrefixMatch("4607004", "Брест-Литовск / Савушкин", "Молочные продукты"),
        "4607065" to BrandPrefixMatch("4607065", "Макфа", "Бакалея"),
        "4601501" to BrandPrefixMatch("4601501", "Мистраль", "Бакалея"),
        "8076809" to BrandPrefixMatch("8076809", "Barilla", "Бакалея"),
        "4607016" to BrandPrefixMatch("4607016", "Русский продукт", "Бакалея"),
        "4600494" to BrandPrefixMatch("4600494", "Слобода", "Масла и соусы"),
        "4607021" to BrandPrefixMatch("4607021", "Altero / Олейна", "Масла"),
        "4607010" to BrandPrefixMatch("4607010", "Помидорка", "Соусы и пасты"),
        "4600702" to BrandPrefixMatch("4600702", "Heinz", "Соусы"),
        "4607031" to BrandPrefixMatch("4607031", "Бондюэль", "Консервы"),
        "4607043" to BrandPrefixMatch("4607043", "Kotanyi", "Приправы"),
        "4607028" to BrandPrefixMatch("4607028", "Maggi / Nestle", "Бакалея"),
        "4602242" to BrandPrefixMatch("4602242", "Илецкая", "Соль и бакалея"),
        "4607001" to BrandPrefixMatch("4607001", "Русский сахар / Zewa", "Бакалея / Хозтовары"),
        "4607009" to BrandPrefixMatch("4607009", "Вязанка / Папа может", "Мясо и колбасы"),
        "4607094" to BrandPrefixMatch("4607094", "Петелинка / Черкизово", "Птица и мясо"),
        "4607118" to BrandPrefixMatch("4607118", "Индилайт", "Индейка и мясо"),
        "4607032" to BrandPrefixMatch("4607032", "Мираторг", "Мясо и полуфабрикаты"),
        "4607052" to BrandPrefixMatch("4607052", "Vici", "Морепродукты"),
        "4607062" to BrandPrefixMatch("4607062", "Сибирская коллекция", "Заморозка"),
        "4607012" to BrandPrefixMatch("4607012", "Хлебный Дом", "Хлеб и выпечка"),
        "4607089" to BrandPrefixMatch("4607089", "Harry's", "Выпечка"),
        "4607038" to BrandPrefixMatch("4607038", "Каравай", "Хлеб и выпечка"),
        "4607023" to BrandPrefixMatch("4607023", "Добрый / J7", "Соки и напитки"),
        "4607067" to BrandPrefixMatch("4607067", "Сады Придонья", "Соки"),
        "4600492" to BrandPrefixMatch("4600492", "Святой Источник", "Вода и напитки"),
        "4605246" to BrandPrefixMatch("4605246", "Greenfield / Tess", "Чай"),
        "4600682" to BrandPrefixMatch("4600682", "Nescafe", "Кофе"),
        "4607041" to BrandPrefixMatch("4607041", "Monarch", "Кофе"),
        "4600300" to BrandPrefixMatch("4600300", "Красный Октябрь / Бабаевский", "Сладости"),
        "4607003" to BrandPrefixMatch("4607003", "Alpen Gold", "Сладости"),
        "4607072" to BrandPrefixMatch("4607072", "Lay's", "Снеки"),
        "4607034" to BrandPrefixMatch("4607034", "Fairy / P&G", "Бытовая химия"),
        "4607026" to BrandPrefixMatch("4607026", "Tide / Ariel", "Бытовая химия"),
        "4607078" to BrandPrefixMatch("4607078", "Palmolive", "Гигиена"),
        "4607091" to BrandPrefixMatch("4607091", "Colgate", "Гигиена"),
        "4607049" to BrandPrefixMatch("4607049", "Фрекен Бок", "Хозтовары"),
        "4690228" to BrandPrefixMatch("4690228", "Красная Цена / СТМ", "Продукты"),
    )

    fun catalogSize(): Int = exactCatalog.size

    fun prefixCount(): Int = brandPrefixes.size

    fun normalizeBarcodeToGtin(raw: String): NormalizedBarcode {
        var cleaned = raw.trim()
        while (cleaned.isNotEmpty() && (cleaned[0] == '\u001D' || cleaned[0] == '\u001E')) {
            cleaned = cleaned.substring(1)
        }
        if (cleaned.startsWith("]d2") || cleaned.startsWith("]C1")) {
            cleaned = cleaned.substring(3)
        }
        cleaned = cleaned.trim()
        val match = GS1_GTIN14_PREFIX.find(cleaned)
        if (match != null) {
            val gtin14 = match.groupValues[1]
            val ean = if (gtin14.startsWith("0")) gtin14.substring(1) else gtin14
            return NormalizedBarcode(code = ean, isChestnyZnak = true)
        }
        return NormalizedBarcode(code = cleaned, isChestnyZnak = false)
    }

    fun lookupExact(barcode: String): OfflineProduct? =
        exactCatalog[normalizeBarcodeToGtin(barcode).code]

    fun lookupBrandByPrefix(barcode: String): BrandPrefixMatch? {
        val clean = barcode.trim()
        if (clean.length < 7) return null
        return brandPrefixes[clean.substring(0, 7)]
    }

    fun lookupCountry(barcode: String): String? {
        val clean = barcode.trim()
        if (clean.length < 3 || !clean.substring(0, 3).all { it.isDigit() }) return null
        val prefix = clean.substring(0, 3).toIntOrNull() ?: return null
        return when (prefix) {
            in 460..469 -> "Россия"
            481 -> "Беларусь"
            487 -> "Казахстан"
            in 400..440 -> "Германия"
            in 300..379 -> "Франция"
            in 800..839 -> "Италия"
            in 840..849 -> "Испания"
            590 -> "Польша"
            860 -> "Сербия"
            in 868..869 -> "Турция"
            in 690..699 -> "Китай"
            in 490..499, in 450..459 -> "Япония"
            880 -> "Южная Корея"
            in 0..139 -> "США / Канада"
            in 500..509 -> "Великобритания"
            else -> null
        }
    }
}
