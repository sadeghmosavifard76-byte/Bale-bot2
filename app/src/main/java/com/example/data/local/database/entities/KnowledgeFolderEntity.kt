package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Stage 9: Folder node for the structured, versioned Knowledge Base («پایگاه دانش پوشه‌بندی‌شده»).
 * Nine built-in Persian folders are seeded automatically on install and lossless v8 -> v9 migration,
 * and AI or the store manager can dynamically create additional custom folders.
 */
@Entity(
    tableName = "knowledge_folders",
    indices = [Index(value = ["slug"], unique = true)]
)
data class KnowledgeFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val slug: String,
    val description: String = "",
    val isSystem: Boolean = false,
    val sortOrder: Int = 100,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val ID_PRODUCTS = "folder_products"
        const val ID_PRICING = "folder_pricing"
        const val ID_SHIPPING = "folder_shipping"
        const val ID_PAYMENT = "folder_payment"
        const val ID_WARRANTY = "folder_warranty"
        const val ID_SIZING = "folder_sizing"
        const val ID_CARE = "folder_care"
        const val ID_POLICIES = "folder_policies"
        const val ID_FAQ = "folder_faq"

        fun defaultFolders(nowEpochMs: Long = System.currentTimeMillis()): List<KnowledgeFolderEntity> = listOf(
            KnowledgeFolderEntity(
                id = ID_PRODUCTS,
                name = "محصولات",
                slug = "products",
                description = "مشخصات محصولات چرمی، مدل‌ها، رنگ‌ها، نوع چرم و دوخت",
                isSystem = true,
                sortOrder = 1,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_PRICING,
                name = "قیمت و تخفیف",
                slug = "pricing",
                description = "قوانین قیمت‌گذاری، تخفیف‌ها، جشنواره‌ها و خرید عمده",
                isSystem = true,
                sortOrder = 2,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_SHIPPING,
                name = "ارسال",
                slug = "shipping",
                description = "پست پیشتاز، تیپاکس، پیک تهران، زمان تحویل و هزینه ارسال",
                isSystem = true,
                sortOrder = 3,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_PAYMENT,
                name = "پرداخت",
                slug = "payment",
                description = "درگاه‌های آنلاین، کارت به کارت، اقساط اسنپ‌پی/ترب‌پی/دیجی‌پی",
                isSystem = true,
                sortOrder = 4,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_WARRANTY,
                name = "گارانتی و مرجوعی",
                slug = "warranty",
                description = "ضمانت اصالت چرم طبیعی، گارانتی دوخت، تعویض و مرجوعی",
                isSystem = true,
                sortOrder = 5,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_SIZING,
                name = "سایز",
                slug = "sizing",
                description = "راهنمای سایزبندی کفش، اندازه‌گیری کف پا، ابعاد کیف و کمربند",
                isSystem = true,
                sortOrder = 6,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_CARE,
                name = "نگهداری چرم",
                slug = "care",
                description = "واکس، کرم چرم، ضدآب‌سازی، تمیز کردن و جلوگیری از ترک",
                isSystem = true,
                sortOrder = 7,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_POLICIES,
                name = "سیاست‌ها",
                slug = "policies",
                description = "قوانین فروشگاه، ساعات کاری، سفارش سفارشی و بسته‌بندی هدیه",
                isSystem = true,
                sortOrder = 8,
                createdAtEpochMs = nowEpochMs
            ),
            KnowledgeFolderEntity(
                id = ID_FAQ,
                name = "سؤالات پرتکرار",
                slug = "faq",
                description = "پاسخ سریع به پرسش‌های متداول مشتریان",
                isSystem = true,
                sortOrder = 9,
                createdAtEpochMs = nowEpochMs
            )
        )

        /**
         * Maps free-text Persian/English categories or topics to one of the 9 built-in folders.
         * Specific operational domains (warranty, shipping, payment, sizing, care, pricing, policies)
         * are checked BEFORE generic leather/product keywords so "گارانتی دوخت و چرم طبیعی" routes to WARRANTY.
         */
        fun mapCategoryToDefaultFolderId(rawCategoryOrText: String): String {
            val s = rawCategoryOrText.trim().lowercase()
                .replace('ي', 'ی')
                .replace('ك', 'ک')
            return when {
                "گارانتی" in s || "ضمانت" in s || "مرجوع" in s || "تعویض" in s || "برگشت" in s || "warranty" in s -> ID_WARRANTY
                "ارسال" in s || "پست" in s || "تیپاکس" in s || "پیک" in s || "تحویل" in s || "shipping" in s -> ID_SHIPPING
                "پرداخت" in s || "درگاه" in s || "کارت" in s || "اقساط" in s || "اسنپ" in s || "زرین" in s || "payment" in s -> ID_PAYMENT
                "سایز" in s || "قالب" in s || "پهنا" in s || "سانتی" in s || "اندازه" in s || "sizing" in s -> ID_SIZING
                "نگهداری" in s || "واکس" in s || "کرم" in s || "تمیز" in s || "شستشو" in s || "باران" in s || "care" in s -> ID_CARE
                "قیمت" in s || "تخفیف" in s || "تومان" in s || "حراج" in s || "عمده" in s || "pricing" in s -> ID_PRICING
                "سیاست" in s || "قانون" in s || "قوانین" in s || "ساعت کاری" in s || "شعبه" in s || "هدیه" in s || "policy" in s -> ID_POLICIES
                "محصول" in s || "کیف" in s || "کفش" in s || "کمربند" in s || "چرم" in s || "دوخت" in s || "product" in s -> ID_PRODUCTS
                else -> ID_FAQ
            }
        }
    }
}
