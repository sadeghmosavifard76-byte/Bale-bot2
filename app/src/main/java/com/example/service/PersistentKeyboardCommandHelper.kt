package com.example.service

import com.example.data.local.OrderRecord
import com.example.data.local.database.entities.OrderEntity
import com.example.data.model.LeatherProduct
import com.example.data.model.ProductCategory
import com.example.data.model.formatToman
import com.example.data.remote.PersistentKeyboardCommand

/**
 * Pure helper utilities for Stage 11 persistent bottom ReplyKeyboard actions:
 * - Category filtering for Bags / Shoes / Belts & Accessories
 * - Unpaid order detection and Persian formatting for «🛒 سفارش‌های من»
 */
object PersistentKeyboardCommandHelper {

    fun isUnpaidOrder(order: OrderRecord): Boolean =
        order.status == OrderEntity.STATUS_DRAFT_INTAKE ||
            order.status == OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT

    fun findOpenUnpaidOrder(orders: List<OrderRecord>): OrderRecord? =
        orders.firstOrNull { isUnpaidOrder(it) }

    fun filterCatalogForCategoryCommand(
        command: PersistentKeyboardCommand,
        products: List<LeatherProduct>
    ): List<LeatherProduct> {
        return when (command) {
            PersistentKeyboardCommand.CategoryBags -> products.filter { p ->
                val cat = p.categoryEnum()
                val title = p.title.lowercase()
                cat == ProductCategory.BAGS_MEN ||
                    cat == ProductCategory.BAGS_WOMEN ||
                    cat == ProductCategory.WALLETS ||
                    "کیف" in title || "کوله" in title
            }
            PersistentKeyboardCommand.CategoryShoes -> products.filter { p ->
                val cat = p.categoryEnum()
                val title = p.title.lowercase()
                cat == ProductCategory.SHOES_FORMAL ||
                    cat == ProductCategory.SHOES_CASUAL ||
                    listOf("کفش", "بوت", "نیم‌بوت", "نیم بوت", "کالج", "لوفر", "کتونی", "صندل").any { it in title }
            }
            PersistentKeyboardCommand.CategoryBelts -> products.filter { p ->
                val cat = p.categoryEnum()
                val title = p.title.lowercase()
                cat == ProductCategory.BELTS ||
                    cat == ProductCategory.CARE ||
                    cat == ProductCategory.GIFT_SETS ||
                    listOf("کمربند", "اکسسوری", "جاکارتی", "جاسوئیچی", "واکس", "بند ساعت", "ست هدیه").any { it in title }
            }
            else -> products
        }
    }

    fun categoryMeta(command: PersistentKeyboardCommand): Triple<String, String, String>? = when (command) {
        PersistentKeyboardCommand.CategoryBags -> Triple("کیف", "👜 کیف‌های چرم طبیعی", "کیف")
        PersistentKeyboardCommand.CategoryShoes -> Triple("کفش", "👞 کفش‌های چرم طبیعی", "کفش")
        PersistentKeyboardCommand.CategoryBelts -> Triple("کمربند و اکسسوری", "🪢 کمربند و اکسسوری چرم طبیعی", "کمربند و اکسسوری")
        else -> null
    }

    fun formatMyOrdersSummary(orders: List<OrderRecord>, shopName: String): String {
        if (orders.isEmpty()) {
            return "🛒 شما هنوز سفارشی در فروشگاه $shopName ثبت نکرده‌اید.\n" +
                "برای مشاهده مدل‌ها و شروع خرید، از دکمه «📋 کاتالوگ» یا دسته‌بندی‌های پایین استفاده کنید."
        }
        return buildString {
            appendLine("🛒 فهرست سفارش‌های شما در $shopName:")
            appendLine()
            orders.take(6).forEachIndexed { idx, order ->
                val statusLabel = OrderEntity.statusLabelFa(order.status)
                val statusIcon = when (order.status) {
                    OrderEntity.STATUS_PAID, OrderEntity.STATUS_PREPARING -> "✅"
                    OrderEntity.STATUS_SHIPPED, OrderEntity.STATUS_DELIVERED -> "📦"
                    OrderEntity.STATUS_CANCELLED -> "❌"
                    else -> "⏳"
                }
                appendLine("${idx + 1}. کد سفارش: ${order.orderCode}")
                if (order.productTitle.isNotBlank()) {
                    val extras = listOfNotNull(
                        order.selectedColor.takeIf { it.isNotBlank() }?.let { "رنگ $it" },
                        order.selectedSize.takeIf { it.isNotBlank() }?.let { "سایز $it" }
                    ).joinToString("، ")
                    val suffix = if (extras.isNotBlank()) " ($extras)" else ""
                    appendLine("   محصول: ${order.productTitle}$suffix")
                }
                appendLine("   وضعیت: $statusIcon $statusLabel")
                if (order.totalPriceToman > 0L) {
                    appendLine("   مبلغ: ${formatToman(order.totalPriceToman)}")
                }
                val postalTracking = order.trackingCode.trim().ifBlank { "هنوز صادر نشده" }
                appendLine("   کد رهگیری پست: $postalTracking")
                if (idx < orders.take(6).lastIndex) appendLine()
            }
            val unpaidCount = orders.count { isUnpaidOrder(it) }
            if (unpaidCount > 0) {
                appendLine()
                append("برای پرداخت سفارش‌های در انتظار پرداخت، روی دکمه پرداخت زیر همین پیام بزنید:")
            }
        }.trim()
    }
}
