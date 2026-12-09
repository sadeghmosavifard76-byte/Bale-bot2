package com.example.data.repository

import com.example.data.local.database.entities.LeatherProductEntity
import com.example.data.model.LeatherProduct
import com.example.data.model.LeatherType
import com.example.data.model.ProductCategory

object StarterProductCatalog {

    fun buildDomainProducts(userId: String = ""): List<LeatherProduct> = listOf(
        LeatherProduct(
            id = "seed_prod_01_briefcase",
            userId = userId,
            title = "کیف اداری دست‌دوز چرم گاوی کلاسیک",
            category = ProductCategory.BAGS_MEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 6_850_000L,
            stockCount = 7L,
            sizes = "۴۰×۳۰ سانتی‌متر (مناسب لپ‌تاپ ۱۵.۶)",
            colors = "عسلی کهنه، قهوه‌ای سوخته، مشکی",
            description = "چرم گاوی تمام‌رخ تبریز با یراق برنجی آنتیک، دوخت موم‌زده و گارانتی ۲۴ ماهه چرم و دوخت.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_02_backpack",
            userId = userId,
            title = "کوله‌پشتی لپ‌تاپ چرم گاوی مدل آرا",
            category = ProductCategory.BAGS_MEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 7_450_000L,
            stockCount = 5L,
            sizes = "۴۳×۳۱×۱۴ سانتی‌متر (لپ‌تاپ ۱۶ اینچ)",
            colors = "مشکی، قهوه‌ای شکلاتی، عسلی",
            description = "محفظه ضربه‌گیر لپ‌تاپ، پشتی طبی تنفس‌پذیر و زیپ فلزی YKK مقاوم در برابر سایش.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_03_men_messenger",
            userId = userId,
            title = "کیف دوشی مردانه چرم شتر مدل سپهر",
            category = ProductCategory.BAGS_MEN.name,
            leatherType = LeatherType.CAMEL.name,
            priceToman = 4_950_000L,
            stockCount = 8L,
            sizes = "۲۸×۲۳×۸ سانتی‌متر (مناسب تبلت و آیپد)",
            colors = "شتری طبیعی، عسلی تیره، مشکی",
            description = "چرم شتر طبیعی بسیار مقاوم و سبک با بافت متراکم، بند دوشی قابل تنظیم و ۳ جیب زیپ‌دار.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_04_diplomat_clutch",
            userId = userId,
            title = "کیف دستی و مدارک مردانه مدل دیپلمات",
            category = ProductCategory.BAGS_MEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 2_890_000L,
            stockCount = 14L,
            sizes = "۲۴×۱۵ سانتی‌متر",
            colors = "مشکی، زرشکی تیره، قهوه‌ای",
            description = "مناسب نگهداری گوشی، دسته چک، پاسپورت و ۱۲ کارت بانکی همراه با بند مچی جداشونده.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_05_women_shoulder",
            userId = userId,
            title = "کیف دوشی کلاسیک زنانه چرم بزی",
            category = ProductCategory.BAGS_WOMEN.name,
            leatherType = LeatherType.GOATSKIN.name,
            priceToman = 4_250_000L,
            stockCount = 9L,
            sizes = "۲۷×۲۰ سانتی‌متر",
            colors = "عسلی، زرشکی، شتری، مشکی",
            description = "سبک، لطیف و مقاوم؛ چرم بزی میلینگ طبیعی با قفل برنجی کلاسیک و بند قابل تنظیم.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_06_women_formal_bag",
            userId = userId,
            title = "کیف دستی مجلسی زنانه چرم گاوی مدل نگین",
            category = ProductCategory.BAGS_WOMEN.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 5_350_000L,
            stockCount = 6L,
            sizes = "۳۰×۲۲×۱۱ سانتی‌متر",
            colors = "مشکی لاکچری، کرم استخوانی، زرشکی",
            description = "طراحی ساختارمند و ایستایی عالی با آستر جیر طبیعی، بند دوشی اضافه و یراق طلایی رنگ‌ثابت.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_07_women_crossbody",
            userId = userId,
            title = "کیف کراس‌بادی روزمره زنانه مدل باران",
            category = ProductCategory.BAGS_WOMEN.name,
            leatherType = LeatherType.GOATSKIN.name,
            priceToman = 3_180_000L,
            stockCount = 11L,
            sizes = "۲۲×۱۶×۷ سانتی‌متر",
            colors = "سبز یشمی، عسلی، مشکی، کاراملی",
            description = "سبک‌ترین مدل روزمره برای خرید و سفر شهری با جیب مخفی پشت و دوخت ظریف دست‌ساز.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_08_women_tote",
            userId = userId,
            title = "کیف توت‌ بگ دانشگاهی و روزمره چرم نبوک مدل آوا",
            category = ProductCategory.BAGS_WOMEN.name,
            leatherType = LeatherType.NUBUCK.name,
            priceToman = 4_790_000L,
            stockCount = 8L,
            sizes = "۳۸×۳۲×۱۲ سانتی‌متر",
            colors = "نسکافه‌ای، طوسی، خاکی، مشکی",
            description = "چرم نبوک مخملی با فضای بسیار جادار برای جزوه و لپ‌تاپ ۱۳ اینچ همراه با کیف کوچک داخلی.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_09_oxford_shoe",
            userId = userId,
            title = "کفش آکسفورد مجلسی چرم طبیعی",
            category = ProductCategory.SHOES_FORMAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 5_400_000L,
            stockCount = 12L,
            sizes = "۴۰، ۴۱، ۴۲، ۴۳، ۴۴، ۴۵",
            colors = "قهوه‌ای گردویی، مشکی",
            description = "رویه چرم گاوی طبیعی، آستر کامل چرم بزی تنفس‌پذیر و کفی طبی ضدلغزش.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_10_derby_shoe",
            userId = userId,
            title = "کفش دربی رسمی چرم گاوی مدل شاهین",
            category = ProductCategory.SHOES_FORMAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 4_980_000L,
            stockCount = 10L,
            sizes = "۴۰، ۴۱، ۴۲، ۴۳، ۴۴",
            colors = "مشکی، عسلی سوخته، قهوه‌ای",
            description = "قالب استاندارد مناسب استفاده طولانی اداری و مجلسی با زیره ترمو سبک و پاشنه ضدسایش.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_11_monk_strap",
            userId = userId,
            title = "کفش مانک‌استرپ سگک‌دار چرم طبیعی مدل راد",
            category = ProductCategory.SHOES_FORMAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 5_850_000L,
            stockCount = 6L,
            sizes = "۴۱، ۴۲، ۴۳، ۴۴، ۴۵",
            colors = "قهوه‌ای ماهگونی، مشکی",
            description = "کفش رسمی دو سگک با چرم تمام‌رخ براق، آستر چرم بزی ضدتعریق و زیره نیولایت ایتالیایی.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_12_suede_loafer",
            userId = userId,
            title = "کفش لوفر کژوال چرم جیر طبیعی مدل تابان",
            category = ProductCategory.SHOES_CASUAL.name,
            leatherType = LeatherType.SUEDE.name,
            priceToman = 3_950_000L,
            stockCount = 15L,
            sizes = "۳۹، ۴۰، ۴۱، ۴۲، ۴۳، ۴۴",
            colors = "سرمه‌ای، خاکی، قهوه‌ای روشن، مشکی",
            description = "فوق‌العاده نرم و منعطف بدون نیاز به بند؛ مناسب استایل نیمه‌رسمی و رانندگی طولانی.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_13_chelsea_boot",
            userId = userId,
            title = "نیم‌بوت چلسی چرم نبوک ضدآب مدل کوهیار",
            category = ProductCategory.SHOES_CASUAL.name,
            leatherType = LeatherType.NUBUCK.name,
            priceToman = 6_200_000L,
            stockCount = 9L,
            sizes = "۴۰، ۴۱، ۴۲، ۴۳، ۴۴، ۴۵",
            colors = "عسلی، زیتونی تیره، مشکی",
            description = "کش جانبی درجه‌یک، زیره عاج‌دار زمستانی ضدلغزش و پوشش محافظ در برابر رطوبت و برف.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_14_leather_sneaker",
            userId = userId,
            title = "کتانی روزمره چرم گاوی طبیعی مدل پارس",
            category = ProductCategory.SHOES_CASUAL.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 4_350_000L,
            stockCount = 16L,
            sizes = "۳۸، ۳۹، ۴۰، ۴۱، ۴۲، ۴۳، ۴۴",
            colors = "سفید استخوانی، مشکی، سرمه‌ای",
            description = "رویه و آستر کامل چرم طبیعی بدون ایجاد بو، کفی مموری‌فوم طبی و زیره EVA بسیار سبک.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_15_long_wallet",
            userId = userId,
            title = "کیف پول کتی دست‌دوز چرم گاوی کلاسیک",
            category = ProductCategory.WALLETS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 1_450_000L,
            stockCount = 22L,
            sizes = "۱۹×۹.۵ سانتی‌متر",
            colors = "عسلی، مشکی، قهوه‌ای سوخته، زرشکی",
            description = "دوخت سراجی با نخ موم‌زده، دارای ۱۲ جای کارت، محفظه اسکناس و جیب زیپ‌دار سکه.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_16_slim_cardholder",
            userId = userId,
            title = "کیف پول جیبی اسلیم و جاکارتی چرم بزی",
            category = ProductCategory.WALLETS.name,
            leatherType = LeatherType.GOATSKIN.name,
            priceToman = 980_000L,
            stockCount = 28L,
            sizes = "۱۱×۸.۵ سانتی‌متر",
            colors = "مشکی، عسلی، سرمه‌ای، سبز تیره",
            description = "بسیار باریک مناسب جیب جلو؛ ظرفیت ۸ کارت بانکی و گیره اسکناس با دوام بالا.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_17_formal_belt",
            userId = userId,
            title = "کمربند رسمی دو‌رو چرم گاوی با سگک چرخشی",
            category = ProductCategory.BELTS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 1_650_000L,
            stockCount = 19L,
            sizes = "۱۱۰، ۱۱۵، ۱۲۰، ۱۲۵ سانتی‌متر (پهنای ۳.۵)",
            colors = "دو‌رو مشکی / قهوه‌ای سوخته",
            description = "چرم گاوی یک‌تکه پرسی بدون پوسته‌شدن با سگک استیل ضدحساسیت قابل چرخش در ۲ ثانیه.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_18_camel_belt",
            userId = userId,
            title = "کمربند اسپرت چرم شتر دست‌دوز با سگک برنجی",
            category = ProductCategory.BELTS.name,
            leatherType = LeatherType.CAMEL.name,
            priceToman = 1_890_000L,
            stockCount = 13L,
            sizes = "۱۰۵، ۱۱۰، ۱۱۵، ۱۲۰، ۱۲۵ سانتی‌متر (پهنای ۴)",
            colors = "عسلی کهنه، شتری، قهوه‌ای",
            description = "تک‌لایه ضخیم ۴ میلی‌متری از چرم شتر طبیعی، مناسب شلوار جین و کتان با سگک برنج خالص.",
            featured = false
        ),
        LeatherProduct(
            id = "seed_prod_19_luxury_gift_set",
            userId = userId,
            title = "ست هدیه لوکس ۳ تکه چرم طبیعی (کیف پول، کمربند، جاکلیدی)",
            category = ProductCategory.GIFT_SETS.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 3_490_000L,
            stockCount = 11L,
            sizes = "جعبه هدیه چوبی و مخملی استاندارد",
            colors = "مشکی، قهوه‌ای سوخته، عسلی",
            description = "شامل کیف پول کتی، کمربند رسمی چرم گاوی و جاکلیدی ست همراه با جعبه کادویی و کارت ضمانت.",
            featured = true
        ),
        LeatherProduct(
            id = "seed_prod_20_care_kit",
            userId = userId,
            title = "پک کامل واکس و مراقبت چرم طبیعی با فرچه موی اسب",
            category = ProductCategory.CARE.name,
            leatherType = LeatherType.COWHIDE.name,
            priceToman = 790_000L,
            stockCount = 30L,
            sizes = "پک ۵ تکه (واکس ۱۰۰ میل، لوسیون، فرچه، دستمال)",
            colors = "بی‌رنگ (مناسب همه رنگ‌های چرم)",
            description = "حاوی موم عسل طبیعی و روغن جوجوبا برای نرم‌کردن، تغذیه و افزایش عمر کیف و کفش چرم طبیعی.",
            featured = false
        )
    )

    fun buildRoomEntities(userId: String, nowMs: Long = System.currentTimeMillis()): List<LeatherProductEntity> {
        return buildDomainProducts(userId).mapIndexed { index, p ->
            LeatherProductEntity(
                id = p.id,
                userId = userId,
                title = p.title,
                category = p.category,
                leatherType = p.leatherType,
                priceToman = p.priceToman,
                stockCount = p.stockCount,
                sizes = p.sizes,
                colors = p.colors,
                description = p.description,
                imageUrl = p.imageUrl,
                paymentUrl = p.paymentUrl,
                featured = p.featured,
                createdAt = nowMs - index * 1_000L,
                updatedAt = nowMs
            )
        }
    }
}
