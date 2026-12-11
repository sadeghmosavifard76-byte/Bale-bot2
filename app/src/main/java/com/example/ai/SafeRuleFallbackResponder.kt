package com.example.ai

import com.example.data.model.AutoReplyRule
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman

data class SafeFallbackReply(
    val fallbackKey: String,
    val replyText: String,
    val voiceScript: String,
    val matchedRuleTitle: String,
    val suggestCatalog: Boolean = false,
    val suggestPayment: Boolean = false,
    val matchedProduct: LeatherProduct? = null
)

/**
 * Provides safe, accurate, non-repeating Persian fallback replies when AI fails
 * (network outage, quota exhaustion, or malformed JSON even after 1 repair retry).
 *
 * Guarantees:
 * - Never invents prices, stock, colors, sizes, or payment links.
 * - Prefers active manager-configured [AutoReplyRule]s when relevant.
 * - Tracks [lastFallbackKey] per chatId so the exact same fallback message is NEVER repeated back-to-back.
 */
object SafeRuleFallbackResponder {

    private data class FallbackCandidate(
        val key: String,
        val text: String,
        val voice: String,
        val title: String,
        val suggestCatalog: Boolean = false,
        val suggestPayment: Boolean = false,
        val product: LeatherProduct? = null
    )

    fun pickSafeFallback(
        customerMessage: String,
        analysis: CustomerIntentAnalysis,
        rules: List<AutoReplyRule>,
        products: List<LeatherProduct>,
        shopName: String,
        lastFallbackKey: String
    ): SafeFallbackReply {
        val cleanShop = shopName.trim().ifBlank { "امپراطور چرم" }
        val candidates = mutableListOf<FallbackCandidate>()

        // 1. Active manager-authored AutoReplyRules that match keywords or intent category
        val activeRules = rules.filter { it.active && it.replyText.isNotBlank() }
        val matchingRules = activeRules.filter { rule ->
            rule.matchesInput(customerMessage) || matchesIntentCategory(rule, analysis.primaryIntent)
        }
        matchingRules.forEach { rule ->
            val key = "rule:${rule.id.ifBlank { rule.title.hashCode().toString() }}"
            candidates.add(
                FallbackCandidate(
                    key = key,
                    text = rule.replyText.trim(),
                    voice = rule.replyText.trim(),
                    title = "پاسخ امن از قانون: ${rule.title}",
                    suggestCatalog = analysis.primaryIntent == CustomerIntent.PHOTO_OR_CATALOG_REQUEST,
                    suggestPayment = analysis.wantsPayment
                )
            )
        }

        // 2. If a real catalog product clearly matches, build grounded product-info fallbacks (never invented!)
        val matchedBundle = KnowledgeMatcher.matchContext(
            customerMessage = customerMessage,
            analysis = analysis,
            trainingItems = emptyList(),
            catalogProducts = products,
            maxTraining = 0,
            maxCatalog = 3,
            maxBank = 0
        )
        val bestProd = matchedBundle.bestCatalogProduct
        if (bestProd != null) {
            val specs = buildString {
                if (bestProd.colors.isNotBlank()) append(" | رنگ: ${bestProd.colors}")
                if (bestProd.sizes.isNotBlank()) append(" | سایز: ${bestProd.sizes}")
            }
            candidates.add(
                FallbackCandidate(
                    key = "prod_a:${bestProd.id}",
                    text = "مدل «${bestProd.title}» (${bestProd.leatherTypeEnum().faLabel}) با قیمت دقیق ${formatToman(bestProd.priceToman)} و موجودی ${bestProd.stockCount} عدد در فروشگاه $cleanShop ثبت شده است$specs.\nبرای ثبت سفارش یا دیدن جزئیات روی دکمه‌های زیر بزنید.",
                    voice = "مدل ${bestProd.title} از چرم طبیعی با قیمت ${formatToman(bestProd.priceToman)} موجود است. برای ثبت سفارش یا دیدن مشخصات کامل روی دکمه‌های زیر بزنید.",
                    title = "پاسخ امن کاتالوگ واقعی",
                    suggestPayment = analysis.wantsPayment,
                    product = bestProd
                )
            )
            candidates.add(
                FallbackCandidate(
                    key = "prod_b:${bestProd.id}",
                    text = "بله، «${bestProd.title}» هم‌اکنون در کاتالوگ $cleanShop موجود است (قیمت: ${formatToman(bestProd.priceToman)}، موجودی: ${bestProd.stockCount} عدد).\nاگر رنگ یا سایز خاصی مدنظرتان است بفرمایید تا راهنمایی‌تان کنیم.",
                    voice = "بله، مدل ${bestProd.title} با قیمت ${formatToman(bestProd.priceToman)} در کاتالوگ موجود است. رنگ یا سایز مورد نظرتان را بفرمایید تا سفارشتان را آماده کنیم.",
                    title = "پاسخ امن کاتالوگ واقعی",
                    suggestPayment = analysis.wantsPayment,
                    product = bestProd
                )
            )
        }

        // 3. Intent-tailored non-repeating Persian fallback pool (3 distinct variations per intent)
        candidates.addAll(intentTemplates(analysis.primaryIntent, cleanShop))

        // Select the first candidate whose key != lastFallbackKey (strictly never repeats back-to-back!)
        val chosen = candidates.firstOrNull { it.key != lastFallbackKey }
            ?: candidates.first()

        return SafeFallbackReply(
            fallbackKey = chosen.key,
            replyText = chosen.text,
            voiceScript = chosen.voice,
            matchedRuleTitle = chosen.title,
            suggestCatalog = chosen.suggestCatalog,
            suggestPayment = chosen.suggestPayment,
            matchedProduct = chosen.product
        )
    }

    private fun matchesIntentCategory(rule: AutoReplyRule, intent: CustomerIntent): Boolean {
        val cat = CustomerIntentAnalyzer.normalizePersian("${rule.category} ${rule.title}")
        return when (intent) {
            CustomerIntent.PRICE_INQUIRY -> "قیمت" in cat || "تعرفه" in cat
            CustomerIntent.SIZE_GUIDE -> "سایز" in cat || "اندازه" in cat
            CustomerIntent.LEATHER_AUTHENTICITY -> "اصالت" in cat || "چرم" in cat
            CustomerIntent.PAYMENT_OR_INSTALLMENT -> "پرداخت" in cat || "اقساط" in cat || "کارت" in cat
            CustomerIntent.ORDER_AND_SHIPPING -> "ارسال" in cat || "سفارش" in cat || "پست" in cat
            CustomerIntent.WARRANTY_AND_EXCHANGE -> "گارانتی" in cat || "ضمانت" in cat || "مرجوع" in cat
            CustomerIntent.CARE_AND_MAINTENANCE -> "نگهداری" in cat || "واکس" in cat
            else -> false
        }
    }

    private fun intentTemplates(intent: CustomerIntent, shop: String): List<FallbackCandidate> = when (intent) {
        CustomerIntent.GREETING -> listOf(
            FallbackCandidate(
                key = "tpl:greet:1",
                text = "سلام و عرض ادب، خوش آمدید به فروشگاه $shop! 🌹\nدنبال کیف چرم هستید یا کفش؟ مدل یا سبک مدنظرتان را بفرمایید تا بهترین گزینه‌های کاتالوگ را به شما معرفی کنیم.",
                voice = "سلام و عرض ادب، به فروشگاه $shop خوش آمدید. بفرمایید دنبال کیف چرم هستید یا کفش تا بهترین مدل‌های موجود را خدمتتان معرفی کنم.",
                title = "پاسخ امن خوش‌آمدگویی",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:greet:2",
                text = "درود بر شما، خیلی خوشحالیم در $shop در خدمتتان هستیم.\nمی‌توانید از دکمه کاتالوگ زیر مدل‌های موجود را ببینید یا بنویسید چه رنگ و سایزی می‌خواهید.",
                voice = "درود بر شما، در فروشگاه $shop در خدمتتان هستیم. می‌توانید مدل‌های موجود را از دکمه کاتالوگ ببینید یا نیازتان را برایمان بنویسید.",
                title = "پاسخ امن خوش‌آمدگویی",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:greet:3",
                text = "سلام عزیز، روزتان بخیر! برای انتخاب کیف، کفش یا ست چرم طبیعی در $shop همراه شما هستیم؛ بفرمایید چطور کمکتان کنیم؟",
                voice = "سلام و روز بخیر. برای انتخاب کیف، کفش یا ست چرم طبیعی در فروشگاه $shop کنار شما هستیم. بفرمایید چطور می‌توانم کمکتان کنم.",
                title = "پاسخ امن خوش‌آمدگویی",
                suggestCatalog = true
            )
        )
        CustomerIntent.PRICE_INQUIRY -> listOf(
            FallbackCandidate(
                key = "tpl:price:1",
                text = "برای اعلام قیمت دقیق و موجودی لحظه‌ای، لطفاً نام مدل موردنظرتان را از کاتالوگ $shop انتخاب کنید یا بنویسید چه نوع کیف یا کفشی مدنظرتان است.",
                voice = "برای اعلام قیمت دقیق، لطفاً مدل مورد نظرتان را از کاتالوگ انتخاب کنید یا بفرمایید دنبال چه مدل کیف یا کفشی هستید.",
                title = "پاسخ امن استعلام قیمت",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:price:2",
                text = "قیمت همه مدل‌های چرم طبیعی در کاتالوگ فروشگاه $shop به‌روز ثبت شده است.\nاز دکمه زیر کاتالوگ را باز کنید تا قیمت دقیق و رنگ‌بندی هر مدل را ببینید.",
                voice = "قیمت دقیق همه مدل‌ها در کاتالوگ فروشگاه ثبت شده است. از دکمه کاتالوگ زیر می‌توانید قیمت و مشخصات هر مدل را ببینید.",
                title = "پاسخ امن استعلام قیمت",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:price:3",
                text = "چشم، با کمال میل قیمت دقیق را خدمتتان اعلام می‌کنیم؛ فقط بفرمایید کدام مدل (کیف اداری، دوشی، کفش یا کمربند) و چه رنگی مدنظرتان است؟",
                voice = "با کمال میل قیمت دقیق را اعلام می‌کنیم. فقط بفرمایید کدام مدل کیف یا کفش و چه رنگی مدنظرتان است.",
                title = "پاسخ امن استعلام قیمت",
                suggestCatalog = true
            )
        )
        CustomerIntent.SIZE_GUIDE -> listOf(
            FallbackCandidate(
                key = "tpl:size:1",
                text = "برای انتخاب سایز دقیق کفش، کافی است کف پا را روی کاغذ بگذارید و فاصله پاشنه تا بلندترین انگشت را به سانتی‌متر برایمان بنویسید تا دقیق‌ترین سایز را راهنمایی کنیم.",
                voice = "برای انتخاب سایز دقیق کفش، طول کف پا از پاشنه تا بلندترین انگشت را به سانتی‌متر برایمان بفرستید تا دقیق‌ترین سایز را به شما پیشنهاد بدهیم.",
                title = "پاسخ امن راهنمای سایز"
            ),
            FallbackCandidate(
                key = "tpl:size:2",
                text = "اگر سایز همیشگی کفش‌تان و مدل مورد نظرتان را بفرمایید، قالب همان مدل را بررسی می‌کنیم تا دقیق و راحت پای‌تان باشد.",
                voice = "سایز همیشگی و مدل مورد نظرتان را بفرمایید تا قالب همان مدل را برایتان بررسی کنیم.",
                title = "پاسخ امن راهنمای سایز"
            ),
            FallbackCandidate(
                key = "tpl:size:3",
                text = "برای اطمینان از راحتی کفش چرم طبیعی، معمولاً طول کف پا به سانتی‌متر بهترین معیار است؛ اندازه‌اش را بفرستید تا سایز مناسب کاتالوگ را چک کنیم.",
                voice = "بهترین معیار برای انتخاب سایز کفش، اندازه کف پا به سانتی‌متر است. اندازه را ارسال کنید تا سایز مناسب را برایتان چک کنیم.",
                title = "پاسخ امن راهنمای سایز"
            )
        )
        CustomerIntent.LEATHER_AUTHENTICITY -> listOf(
            FallbackCandidate(
                key = "tpl:auth:1",
                text = "تمامی محصولات فروشگاه $shop از چرم طبیعی اصل تولید می‌شوند و با تضمین اصالت ارائه می‌گردند.\nبافت طبیعی، تنفس‌پذیری و دوام بالا ویژگی اصلی چرم طبیعی است. کدام مدل را می‌پسندید؟",
                voice = "همه محصولات فروشگاه $shop از چرم طبیعی اصل با تضمین اصالت هستند. بفرمایید کدام مدل مدنظرتان است تا جزئیات چرم آن را توضیح بدهم.",
                title = "پاسخ امن اصالت چرم",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:auth:2",
                text = "خیالتان از بابت اصالت کاملاً راحت باشد؛ محصولات $shop چرم طبیعی درجه‌یک (گاوی، بزی یا شتری بر اساس مشخصات هر مدل) هستند.\nبرای دیدن جزئیات هر مدل می‌توانید کاتالوگ زیر را مشاهده کنید.",
                voice = "خیالتان از اصالت چرم راحت باشد. نوع دقیق چرم هر محصول در کاتالوگ ثبت شده و می‌توانید از دکمه زیر ببینید.",
                title = "پاسخ امن اصالت چرم",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:auth:3",
                text = "چرم طبیعی در مقایسه با چرم مصنوعی پوسته‌پوسته نمی‌شود و با نگهداری درست سال‌ها زیبایی خود را حفظ می‌کند. اگر مدل خاصی مدنظرتان است نامش را بفرمایید.",
                voice = "چرم طبیعی اصل پوسته‌پوسته نمی‌شود و با نگهداری درست سال‌ها دوام دارد. نام مدل مورد نظرتان را بفرمایید تا دقیق راهنمایی‌تان کنیم.",
                title = "پاسخ امن اصالت چرم",
                suggestCatalog = true
            )
        )
        CustomerIntent.PAYMENT_OR_INSTALLMENT -> listOf(
            FallbackCandidate(
                key = "tpl:pay:1",
                text = "روش‌های پرداخت فعال فروشگاه $shop از دکمه‌های زیر در دسترس شماست.\nلطفاً روش پرداخت دلخواهتان را انتخاب کنید تا لینک یا راهنمای دقیق آن برایتان ارسال شود.",
                voice = "روش‌های پرداخت فعال فروشگاه در دکمه‌های زیر قرار گرفته است. روش مورد نظرتان را انتخاب کنید تا لینک یا اطلاعات پرداخت برایتان ارسال شود.",
                title = "پاسخ امن روش پرداخت",
                suggestPayment = true
            ),
            FallbackCandidate(
                key = "tpl:pay:2",
                text = "برای نهایی کردن سفارش و پرداخت، می‌توانید از دکمه‌های پرداخت فعال زیر استفاده کنید یا نام درگاه دلخواهتان را بنویسید.",
                voice = "برای پرداخت و نهایی کردن سفارش، یکی از روش‌های پرداخت زیر را انتخاب کنید یا نام درگاه مدنظرتان را بنویسید.",
                title = "پاسخ امن روش پرداخت",
                suggestPayment = true
            ),
            FallbackCandidate(
                key = "tpl:pay:3",
                text = "همه درگاه‌های فعال فروشگاه $shop در منوی زیر آماده هستند؛ پس از انتخاب مدل و روش پرداخت، سفارشتان سریع ثبت می‌شود.",
                voice = "درگاه‌های فعال فروشگاه در منوی زیر آماده هستند. روش پرداخت دلخواهتان را انتخاب کنید تا سفارشتان ثبت شود.",
                title = "پاسخ امن روش پرداخت",
                suggestPayment = true
            )
        )
        CustomerIntent.ORDER_AND_SHIPPING -> listOf(
            FallbackCandidate(
                key = "tpl:order:1",
                text = "برای ثبت سفارش در $shop، لطفاً مدل انتخابی، رنگ، سایز (در صورت نیاز) و شهر مقصد را بفرمایید تا سریع راهنمایی‌تان کنیم.",
                voice = "برای ثبت سفارش، مدل انتخابی، رنگ، سایز و شهر مقصد را برایمان بنویسید تا سفارشتان را سریع هماهنگ کنیم.",
                title = "پاسخ امن ثبت سفارش",
                suggestPayment = true
            ),
            FallbackCandidate(
                key = "tpl:order:2",
                text = "سفارش‌ها با بسته‌بندی ایمن به سراسر ایران ارسال می‌شوند.\nکدام مدل از کاتالوگ را انتخاب کرده‌اید تا موجودی و مرحله پرداخت را هماهنگ کنیم؟",
                voice = "سفارش‌ها با بسته‌بندی ایمن به سراسر ایران ارسال می‌شوند. مدل انتخابی‌تان را بفرمایید تا مرحله پرداخت را هماهنگ کنیم.",
                title = "پاسخ امن ثبت سفارش",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:order:3",
                text = "با کمال میل سفارشتان را ثبت می‌کنیم؛ کافی است محصول و روش پرداخت دلخواه را از دکمه‌های زیر انتخاب بفرمایید.",
                voice = "با کمال میل سفارشتان را ثبت می‌کنیم. کافی است محصول و روش پرداخت را از دکمه‌های زیر انتخاب کنید.",
                title = "پاسخ امن ثبت سفارش",
                suggestPayment = true
            )
        )
        else -> listOf(
            FallbackCandidate(
                key = "tpl:gen:1",
                text = "سپاس از پیام شما در فروشگاه $shop! 🌹\nبفرمایید دنبال چه مدل کیف یا کفش چرم طبیعی هستید (مثلاً کیف اداری، دوشی، کفش مجلسی یا کژوال) تا بهترین گزینه‌های کاتالوگ را معرفی کنیم.",
                voice = "سپاس از پیام شما در فروشگاه $shop. بفرمایید دنبال چه مدل کیف یا کفش چرم طبیعی هستید تا بهترین گزینه‌های موجود را به شما معرفی کنیم.",
                title = "پاسخ امن مشاوره فروش",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:gen:2",
                text = "در خدمتتان هستیم! برای مشاهده مدل‌ها و قیمت‌های دقیق می‌توانید از دکمه «کاتالوگ محصولات» زیر استفاده کنید یا رنگ و سایز مدنظرتان را بنویسید.",
                voice = "در خدمتتان هستیم. می‌توانید از دکمه کاتالوگ زیر مدل‌ها و قیمت‌های دقیق را ببینید یا رنگ و سایز دلخواهتان را بنویسید.",
                title = "پاسخ امن مشاوره فروش",
                suggestCatalog = true
            ),
            FallbackCandidate(
                key = "tpl:gen:3",
                text = "پیام شما دریافت شد. اگر درباره انتخاب مدل، سایز، نگهداری چرم یا روش پرداخت سؤالی دارید، همین‌جا بفرمایید یا از منوی زیر گزینه مورد نظر را انتخاب کنید.",
                voice = "پیام شما دریافت شد. هر سؤالی درباره انتخاب مدل، سایز یا روش پرداخت دارید بفرمایید یا از دکمه‌های زیر استفاده کنید.",
                title = "پاسخ امن مشاوره فروش",
                suggestCatalog = true
            )
        )
    }
}
