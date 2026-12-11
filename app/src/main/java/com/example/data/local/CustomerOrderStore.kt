package com.example.data.local

import com.example.data.local.database.dao.CustomerDao
import com.example.data.local.database.dao.OrderDao
import com.example.data.local.database.entities.CustomerEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.util.PiiEncryptor
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Structured Iranian postal shipping address (encrypted as JSON when stored in Room).
 */
data class ShippingAddress(
    val province: String = "",
    val city: String = "",
    val streetAddress: String = "",
    val plaque: String = "",
    val unit: String = "",
    val postalCode: String = "",
    val deliveryNote: String = ""
) {
    fun hasStreetCore(): Boolean =
        province.isNotBlank() && city.isNotBlank() && streetAddress.isNotBlank() && plaque.isNotBlank()

    fun isCompleteForShipping(): Boolean =
        hasStreetCore() && postalCode.length == 10

    fun hasAnyPart(): Boolean =
        province.isNotBlank() || city.isNotBlank() || streetAddress.isNotBlank() ||
            plaque.isNotBlank() || unit.isNotBlank() || postalCode.isNotBlank() || deliveryNote.isNotBlank()

    fun formatFullFa(): String = buildString {
        val parts = mutableListOf<String>()
        if (province.isNotBlank()) parts.add("استان $province")
        if (city.isNotBlank()) parts.add("شهر $city")
        if (streetAddress.isNotBlank()) parts.add(streetAddress)
        if (plaque.isNotBlank()) parts.add("پلاک $plaque")
        if (unit.isNotBlank()) parts.add("واحد $unit")
        append(parts.joinToString("، "))
        if (postalCode.isNotBlank()) {
            if (isNotEmpty()) append("\n")
            append("کد پستی: ${SecretMasker.toPersianDigits(postalCode)}")
        }
        if (deliveryNote.isNotBlank()) {
            if (isNotEmpty()) append("\n")
            append("توضیح ارسال: $deliveryNote")
        }
    }.trim()

    fun formatMaskedForCustomerFa(): String = SecretMasker.maskAddressPreview(
        province = province,
        city = city,
        streetAddress = streetAddress,
        plaque = plaque,
        unit = unit,
        postalCode = postalCode
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("province", province.trim())
        put("city", city.trim())
        put("streetAddress", streetAddress.trim())
        put("plaque", plaque.trim())
        put("unit", unit.trim())
        put("postalCode", postalCode.trim())
        put("deliveryNote", deliveryNote.trim())
    }

    fun fingerprint(): String = listOf(province, city, streetAddress, plaque, unit, postalCode)
        .joinToString("|") { it.trim().lowercase() }

    companion object {
        fun fromJson(raw: String?): ShippingAddress {
            if (raw.isNullOrBlank()) return ShippingAddress()
            return runCatching {
                val obj = JSONObject(raw)
                ShippingAddress(
                    province = obj.optString("province", "").trim(),
                    city = obj.optString("city", "").trim(),
                    streetAddress = obj.optString("streetAddress", "").trim(),
                    plaque = obj.optString("plaque", "").trim(),
                    unit = obj.optString("unit", "").trim(),
                    postalCode = obj.optString("postalCode", "").trim(),
                    deliveryNote = obj.optString("deliveryNote", "").trim()
                )
            }.getOrDefault(ShippingAddress(streetAddress = raw.trim()))
        }

        fun listToJson(list: List<ShippingAddress>): String {
            val arr = JSONArray()
            list.forEach { if (it.hasAnyPart()) arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJson(raw: String?): List<ShippingAddress> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val addr = fromJson(item.toString())
                        if (addr.hasAnyPart()) add(addr)
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

/** Decrypted domain model for a Customer profile (Stage 7). */
data class CustomerRecord(
    val chatId: String,
    val customerCode: String,
    val fullName: String = "",
    val baleUsername: String = "",
    val mobile: String = "",
    val landline: String = "",
    val primaryAddress: ShippingAddress = ShippingAddress(),
    val savedAddresses: List<ShippingAddress> = emptyList(),
    val birthDateJalali: String = "",
    val leatherPreference: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun hasSavedOrderProfile(): Boolean =
        fullName.isNotBlank() && mobile.length == 11 && primaryAddress.isCompleteForShipping()
}

/** Decrypted domain model for a structured Order (Stage 7). */
data class OrderRecord(
    val id: String = UUID.randomUUID().toString(),
    val orderCode: String,
    val chatId: String,
    val customerCode: String,
    val customerName: String = "",
    val mobile: String = "",
    val landline: String = "",
    val shippingAddress: ShippingAddress = ShippingAddress(),
    val productId: String = "",
    val productTitle: String = "",
    val selectedColor: String = "",
    val selectedSize: String = "",
    val quantity: Int = 1,
    val unitPriceToman: Long = 0L,
    val totalPriceToman: Long = 0L,
    val paymentGateway: String = "",
    val trackingCode: String = "",
    val status: String = OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT,
    val deliveryNote: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Room-backed store for Stage 7 Customers & Orders with AES-256-GCM PII encryption
 * and unique readable Customer Codes (`EC-1001`, `EC-1002`, ...).
 */
class CustomerOrderStore(
    private val customerDao: CustomerDao? = null,
    private val orderDao: OrderDao? = null,
    private val encryptor: PiiEncryptor = PiiEncryptor()
) {
    private val codeGenMutex = Mutex()
    private val memoryCustomers = ConcurrentHashMap<String, CustomerEntity>()
    private val memoryOrders = ConcurrentHashMap<String, OrderEntity>()

    fun observeCustomersMap(): Flow<Map<String, CustomerRecord>> =
        customerDao?.observeAll()?.map { list -> list.map(::decryptCustomer).associateBy { it.chatId } }
            ?: flowOf(memoryCustomers.values.map(::decryptCustomer).associateBy { it.chatId })

    fun observeAllOrders(): Flow<List<OrderRecord>> =
        orderDao?.observeAll()?.map { list -> list.map(::decryptOrder) }
            ?: flowOf(memoryOrders.values.map(::decryptOrder).sortedByDescending { it.updatedAtEpochMs })

    fun observeOrdersByChatId(chatId: String): Flow<List<OrderRecord>> =
        orderDao?.observeByChatId(chatId.trim())?.map { list -> list.map(::decryptOrder) }
            ?: flowOf(
                memoryOrders.values
                    .filter { it.chatId == chatId.trim() }
                    .map(::decryptOrder)
                    .sortedByDescending { it.updatedAtEpochMs }
            )

    suspend fun getOrCreateCustomer(
        chatId: String,
        displayName: String = "",
        username: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): CustomerRecord = codeGenMutex.withLock {
        val cleanChatId = chatId.trim()
        require(cleanChatId.isNotEmpty()) { "شناسه چت مشتری خالی است." }

        val existingEntity = customerDao?.getByChatId(cleanChatId) ?: memoryCustomers[cleanChatId]
        if (existingEntity != null) {
            val decrypted = decryptCustomer(existingEntity)
            val cleanName = displayName.trim().takeIf { isMeaningfulCustomerName(it) }.orEmpty()
            val cleanUser = username.trim()
            val needsUpdate = (decrypted.fullName.isBlank() && cleanName.isNotBlank()) ||
                (decrypted.baleUsername.isBlank() && cleanUser.isNotBlank())
            return@withLock if (needsUpdate) {
                val updated = decrypted.copy(
                    fullName = decrypted.fullName.ifBlank { cleanName },
                    baleUsername = decrypted.baleUsername.ifBlank { cleanUser },
                    updatedAtEpochMs = nowMs
                )
                saveCustomerInternal(updated)
            } else {
                decrypted
            }
        }

        val existingCodes = (customerDao?.getAllCustomerCodes().orEmpty() +
            memoryCustomers.values.map { it.customerCode }).toSet()
        val nextCode = generateNextUniqueCustomerCode(existingCodes)
        val initialName = displayName.trim().takeIf { isMeaningfulCustomerName(it) }.orEmpty()
        val created = CustomerRecord(
            chatId = cleanChatId,
            customerCode = nextCode,
            fullName = initialName,
            baleUsername = username.trim(),
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
        saveCustomerInternal(created)
    }

    suspend fun getCustomer(chatId: String): CustomerRecord? {
        val clean = chatId.trim()
        if (clean.isEmpty()) return null
        val entity = customerDao?.getByChatId(clean) ?: memoryCustomers[clean]
        return entity?.let(::decryptCustomer)
    }

    suspend fun getAllCustomersOnce(): List<CustomerRecord> {
        val entities = customerDao?.getAllOnce() ?: memoryCustomers.values.toList()
        return entities.map(::decryptCustomer)
    }

    suspend fun saveCustomer(record: CustomerRecord): CustomerRecord = codeGenMutex.withLock {
        saveCustomerInternal(record)
    }

    private suspend fun saveCustomerInternal(record: CustomerRecord): CustomerRecord {
        val mergedAddresses = buildMergedAddressList(record.primaryAddress, record.savedAddresses)
        val normalized = record.copy(
            chatId = record.chatId.trim(),
            savedAddresses = mergedAddresses
        )
        val entity = encryptCustomer(normalized)
        memoryCustomers[normalized.chatId] = entity
        customerDao?.upsert(entity)
        return normalized
    }

    suspend fun createOrder(
        chatId: String,
        customer: CustomerRecord,
        productId: String,
        productTitle: String,
        selectedColor: String,
        selectedSize: String,
        quantity: Int,
        unitPriceToman: Long,
        shippingAddress: ShippingAddress,
        mobile: String,
        landline: String = "",
        deliveryNote: String = "",
        paymentGateway: String = "",
        status: String = OrderEntity.STATUS_CONFIRMED_AWAITING_PAYMENT,
        nowMs: Long = System.currentTimeMillis()
    ): OrderRecord = codeGenMutex.withLock {
        val cleanChat = chatId.trim()
        val existingCount = orderDao?.countForChat(cleanChat)
            ?: memoryOrders.values.count { it.chatId == cleanChat }
        val orderCode = "${customer.customerCode}-${(existingCount + 1).toString().padStart(2, '0')}"
        val safeQty = quantity.coerceAtLeast(1)
        val record = OrderRecord(
            id = UUID.randomUUID().toString(),
            orderCode = orderCode,
            chatId = cleanChat,
            customerCode = customer.customerCode,
            customerName = customer.fullName,
            mobile = mobile.trim(),
            landline = landline.trim(),
            shippingAddress = shippingAddress,
            productId = productId.trim(),
            productTitle = productTitle.trim(),
            selectedColor = selectedColor.trim(),
            selectedSize = selectedSize.trim(),
            quantity = safeQty,
            unitPriceToman = unitPriceToman.coerceAtLeast(0L),
            totalPriceToman = (unitPriceToman.coerceAtLeast(0L) * safeQty),
            paymentGateway = paymentGateway.trim(),
            status = status,
            deliveryNote = deliveryNote.trim(),
            createdAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs
        )
        val entity = encryptOrder(record)
        memoryOrders[entity.id] = entity
        orderDao?.upsert(entity)
        record
    }

    suspend fun updateOrderStatus(orderId: String, newStatus: String) {
        if (orderId.isBlank()) return
        val now = System.currentTimeMillis()
        orderDao?.updateStatus(orderId, newStatus, now)
        memoryOrders[orderId]?.let { existing ->
            memoryOrders[orderId] = existing.copy(status = newStatus, updatedAtEpochMs = now)
        }
    }

    suspend fun getLatestOrderForChat(chatId: String): OrderRecord? {
        val entity = orderDao?.getLatestForChat(chatId.trim())
            ?: memoryOrders.values.filter { it.chatId == chatId.trim() }.maxByOrNull { it.updatedAtEpochMs }
        return entity?.let(::decryptOrder)
    }

    private fun encryptCustomer(r: CustomerRecord): CustomerEntity = CustomerEntity(
        chatId = r.chatId,
        customerCode = r.customerCode,
        fullName = r.fullName.trim(),
        baleUsername = r.baleUsername.trim(),
        mobileEncrypted = encryptor.encrypt(r.mobile),
        landlineEncrypted = encryptor.encrypt(r.landline),
        primaryAddressEncrypted = if (r.primaryAddress.hasAnyPart()) {
            encryptor.encrypt(r.primaryAddress.toJson().toString())
        } else "",
        savedAddressesEncrypted = if (r.savedAddresses.isNotEmpty()) {
            encryptor.encrypt(ShippingAddress.listToJson(r.savedAddresses))
        } else "",
        birthDateJalali = r.birthDateJalali.trim(),
        leatherPreference = r.leatherPreference.trim(),
        createdAtEpochMs = r.createdAtEpochMs,
        updatedAtEpochMs = r.updatedAtEpochMs
    )

    private fun decryptCustomer(e: CustomerEntity): CustomerRecord = CustomerRecord(
        chatId = e.chatId,
        customerCode = e.customerCode,
        fullName = e.fullName,
        baleUsername = e.baleUsername,
        mobile = encryptor.decrypt(e.mobileEncrypted),
        landline = encryptor.decrypt(e.landlineEncrypted),
        primaryAddress = ShippingAddress.fromJson(encryptor.decrypt(e.primaryAddressEncrypted)),
        savedAddresses = ShippingAddress.listFromJson(encryptor.decrypt(e.savedAddressesEncrypted)),
        birthDateJalali = e.birthDateJalali,
        leatherPreference = e.leatherPreference,
        createdAtEpochMs = e.createdAtEpochMs,
        updatedAtEpochMs = e.updatedAtEpochMs
    )

    private fun encryptOrder(r: OrderRecord): OrderEntity = OrderEntity(
        id = r.id,
        orderCode = r.orderCode,
        chatId = r.chatId,
        customerCode = r.customerCode,
        customerName = r.customerName.trim(),
        mobileEncrypted = encryptor.encrypt(r.mobile),
        landlineEncrypted = encryptor.encrypt(r.landline),
        shippingAddressEncrypted = if (r.shippingAddress.hasAnyPart()) {
            encryptor.encrypt(r.shippingAddress.toJson().toString())
        } else "",
        productId = r.productId,
        productTitle = r.productTitle,
        selectedColor = r.selectedColor,
        selectedSize = r.selectedSize,
        quantity = r.quantity,
        unitPriceToman = r.unitPriceToman,
        totalPriceToman = r.totalPriceToman,
        paymentGateway = r.paymentGateway,
        trackingCode = r.trackingCode,
        status = r.status,
        deliveryNote = r.deliveryNote,
        createdAtEpochMs = r.createdAtEpochMs,
        updatedAtEpochMs = r.updatedAtEpochMs
    )

    private fun decryptOrder(e: OrderEntity): OrderRecord = OrderRecord(
        id = e.id,
        orderCode = e.orderCode,
        chatId = e.chatId,
        customerCode = e.customerCode,
        customerName = e.customerName,
        mobile = encryptor.decrypt(e.mobileEncrypted),
        landline = encryptor.decrypt(e.landlineEncrypted),
        shippingAddress = ShippingAddress.fromJson(encryptor.decrypt(e.shippingAddressEncrypted)),
        productId = e.productId,
        productTitle = e.productTitle,
        selectedColor = e.selectedColor,
        selectedSize = e.selectedSize,
        quantity = e.quantity,
        unitPriceToman = e.unitPriceToman,
        totalPriceToman = e.totalPriceToman,
        paymentGateway = e.paymentGateway,
        trackingCode = e.trackingCode,
        status = e.status,
        deliveryNote = e.deliveryNote,
        createdAtEpochMs = e.createdAtEpochMs,
        updatedAtEpochMs = e.updatedAtEpochMs
    )

    companion object {
        private const val CODE_PREFIX = "EC-"
        private const val START_NUMBER = 1001

        fun generateNextUniqueCustomerCode(existingCodes: Set<String>): String {
            var maxNum = START_NUMBER - 1
            for (code in existingCodes) {
                val suffix = code.removePrefix(CODE_PREFIX).toIntOrNull()
                if (suffix != null && suffix > maxNum) maxNum = suffix
            }
            var candidate = maxNum + 1
            while ("$CODE_PREFIX$candidate" in existingCodes) {
                candidate++
            }
            return "$CODE_PREFIX$candidate"
        }

        private fun isMeaningfulCustomerName(name: String): Boolean {
            val clean = name.trim()
            if (clean.length < 2) return false
            val generic = setOf("مشتری بله", "کاربر بله", "کاربر", "مشتری", "user", "unknown")
            return clean.lowercase() !in generic
        }

        private fun buildMergedAddressList(
            primary: ShippingAddress,
            existing: List<ShippingAddress>
        ): List<ShippingAddress> {
            val all = (listOf(primary) + existing).filter { it.hasAnyPart() }
            val seen = LinkedHashMap<String, ShippingAddress>()
            for (addr in all) {
                val fp = addr.fingerprint()
                if (fp !in seen) seen[fp] = addr
            }
            return seen.values.take(6).toList()
        }
    }
}
