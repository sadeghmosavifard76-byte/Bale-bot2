package com.example.data.local

import com.example.data.local.database.dao.CustomerDao
import com.example.data.local.database.dao.OrderDao
import com.example.data.local.database.entities.CustomerEntity
import com.example.data.local.database.entities.OrderEntity
import com.example.util.PiiDecryptResult
import com.example.util.PiiEncryptionException
import com.example.util.PiiEncryptor
import com.example.util.SecretMasker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.firstOrNull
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

/** Decrypted domain model for a Customer profile (Stage 7), with explicit unreadable-PII state. */
data class CustomerRecord(
    val chatId: String,
    val customerCode: String,
    val fullName: String = "",
    val baleUsername: String = "",
    val mobile: String = "",
    val mobileUnreadable: Boolean = false,
    val landline: String = "",
    val landlineUnreadable: Boolean = false,
    val primaryAddress: ShippingAddress = ShippingAddress(),
    val primaryAddressUnreadable: Boolean = false,
    val savedAddresses: List<ShippingAddress> = emptyList(),
    val savedAddressesUnreadable: Boolean = false,
    val birthDateJalali: String = "",
    val leatherPreference: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    val hasUnreadablePii: Boolean
        get() = mobileUnreadable || landlineUnreadable || primaryAddressUnreadable || savedAddressesUnreadable

    fun hasSavedOrderProfile(): Boolean =
        !hasUnreadablePii && fullName.isNotBlank() && mobile.length == 11 && primaryAddress.isCompleteForShipping()

    fun mobileDisplayFa(): String = when {
        mobileUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        mobile.isNotBlank() -> mobile
        else -> ""
    }

    fun landlineDisplayFa(): String = when {
        landlineUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        landline.isNotBlank() -> landline
        else -> ""
    }

    fun primaryAddressDisplayFa(): String = when {
        primaryAddressUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        primaryAddress.hasAnyPart() -> primaryAddress.formatFullFa()
        else -> ""
    }
}

/** Decrypted domain model for a structured Order (Stage 7), with explicit unreadable-PII state. */
data class OrderRecord(
    val id: String = UUID.randomUUID().toString(),
    val orderCode: String,
    val chatId: String,
    val customerCode: String,
    val customerName: String = "",
    val mobile: String = "",
    val mobileUnreadable: Boolean = false,
    val landline: String = "",
    val landlineUnreadable: Boolean = false,
    val shippingAddress: ShippingAddress = ShippingAddress(),
    val shippingAddressUnreadable: Boolean = false,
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
) {
    val hasUnreadablePii: Boolean
        get() = mobileUnreadable || landlineUnreadable || shippingAddressUnreadable

    fun mobileDisplayFa(): String = when {
        mobileUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        mobile.isNotBlank() -> mobile
        else -> ""
    }

    fun landlineDisplayFa(): String = when {
        landlineUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        landline.isNotBlank() -> landline
        else -> ""
    }

    fun shippingAddressDisplayFa(): String = when {
        shippingAddressUnreadable -> PiiEncryptor.UNREADABLE_LABEL_FA
        shippingAddress.hasAnyPart() -> shippingAddress.formatFullFa()
        else -> ""
    }
}

/**
 * Room-backed store for Stage 7 Customers & Orders with AES-256-GCM PII encryption
 * and unique readable Customer Codes (`EC-1001`, `EC-1002`, ...).
 *
 * Security invariants:
 * - On encryption failure (e.g. Android Keystore unavailable), existing persisted rows are NEVER
 *   cleared or overwritten with plaintext; a manager-facing Persian notice («ذخیره‌ی امن ممکن نشد»)
 *   is emitted on [securityNoticeEvents] and [PiiEncryptionException] is thrown.
 * - On decryption failure, fields are explicitly marked unreadable («غیرقابل خواندن») instead of
 *   silently returning empty strings.
 */
class CustomerOrderStore(
    private val customerDao: CustomerDao? = null,
    private val orderDao: OrderDao? = null,
    private val encryptor: PiiEncryptor = PiiEncryptor()
) {
    private val codeGenMutex = Mutex()
    private val memoryCustomers = ConcurrentHashMap<String, CustomerEntity>()
    private val memoryOrders = ConcurrentHashMap<String, OrderEntity>()

    private val _securityNoticeEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val securityNoticeEvents: SharedFlow<String> = _securityNoticeEvents.asSharedFlow()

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
            val cleanName = displayName.trim().takeIf { isMeaningfulCustomerName(it) }.orEmpty()
            val cleanUser = username.trim()
            val needsUpdate = (existingEntity.fullName.isBlank() && cleanName.isNotBlank()) ||
                (existingEntity.baleUsername.isBlank() && cleanUser.isNotBlank())
            return@withLock if (needsUpdate) {
                // Update ONLY non-PII metadata directly on the existing entity so encrypted PII columns
                // are NEVER cleared or re-encrypted unnecessarily (even if Keystore is temporarily unavailable).
                val updatedEntity = existingEntity.copy(
                    fullName = existingEntity.fullName.ifBlank { cleanName },
                    baleUsername = existingEntity.baleUsername.ifBlank { cleanUser },
                    updatedAtEpochMs = nowMs
                )
                memoryCustomers[cleanChatId] = updatedEntity
                customerDao?.upsert(updatedEntity)
                decryptCustomer(updatedEntity)
            } else {
                decryptCustomer(existingEntity)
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

    /**
     * Encrypts and saves [record].
     * If encryption fails, the existing stored record is left completely untouched,
     * [PiiEncryptor.MANAGER_ERROR_MESSAGE_FA] is emitted on [securityNoticeEvents],
     * and [PiiEncryptionException] is thrown.
     */
    suspend fun saveCustomer(record: CustomerRecord): CustomerRecord = codeGenMutex.withLock {
        saveCustomerInternal(record)
    }

    private suspend fun saveCustomerInternal(record: CustomerRecord): CustomerRecord {
        val cleanChatId = record.chatId.trim()
        val existingEntity = customerDao?.getByChatId(cleanChatId) ?: memoryCustomers[cleanChatId]
        val mergedAddresses = buildMergedAddressList(record.primaryAddress, record.savedAddresses)
        val normalized = record.copy(
            chatId = cleanChatId,
            savedAddresses = mergedAddresses
        )
        val entity = try {
            encryptCustomer(normalized, existingEntity)
        } catch (e: PiiEncryptionException) {
            _securityNoticeEvents.tryEmit(PiiEncryptor.MANAGER_ERROR_MESSAGE_FA)
            throw e
        }
        memoryCustomers[normalized.chatId] = entity
        customerDao?.upsert(entity)
        return decryptCustomer(entity)
    }

    /**
     * Encrypts and inserts a new Order.
     * If encryption fails, NO order is persisted (neither cleared nor plaintext),
     * [PiiEncryptor.MANAGER_ERROR_MESSAGE_FA] is emitted on [securityNoticeEvents],
     * and [PiiEncryptionException] is thrown.
     */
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
        val entity = try {
            encryptOrder(record)
        } catch (e: PiiEncryptionException) {
            _securityNoticeEvents.tryEmit(PiiEncryptor.MANAGER_ERROR_MESSAGE_FA)
            throw e
        }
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

    suspend fun getOrdersForChat(chatId: String): List<OrderRecord> {
        val clean = chatId.trim()
        if (clean.isEmpty()) return emptyList()
        val entities = orderDao?.getByChatIdOnce(clean)
            ?: memoryOrders.values
                .filter { it.chatId == clean }
                .sortedByDescending { it.updatedAtEpochMs }
        return entities.map(::decryptOrder)
    }

    suspend fun getAllOrdersOnce(): List<OrderRecord> {
        val fromDao = orderDao?.observeAll()?.firstOrNull()
        val entities = fromDao ?: memoryOrders.values.sortedByDescending { it.updatedAtEpochMs }
        return entities.map(::decryptOrder)
    }

    suspend fun getLatestOrderForChat(chatId: String): OrderRecord? {
        val entity = orderDao?.getLatestForChat(chatId.trim())
            ?: memoryOrders.values.filter { it.chatId == chatId.trim() }.maxByOrNull { it.updatedAtEpochMs }
        return entity?.let(::decryptOrder)
    }

    private fun encryptCustomer(r: CustomerRecord, existing: CustomerEntity?): CustomerEntity {
        val mobileEnc = if (r.mobileUnreadable && r.mobile.isBlank() && existing != null) {
            existing.mobileEncrypted
        } else {
            encryptor.encrypt(r.mobile)
        }
        val landlineEnc = if (r.landlineUnreadable && r.landline.isBlank() && existing != null) {
            existing.landlineEncrypted
        } else {
            encryptor.encrypt(r.landline)
        }
        val primaryAddressEnc = if (r.primaryAddressUnreadable && !r.primaryAddress.hasAnyPart() && existing != null) {
            existing.primaryAddressEncrypted
        } else if (r.primaryAddress.hasAnyPart()) {
            encryptor.encrypt(r.primaryAddress.toJson().toString())
        } else {
            ""
        }
        val savedAddressesEnc = if (r.savedAddressesUnreadable && r.savedAddresses.isEmpty() && existing != null) {
            existing.savedAddressesEncrypted
        } else if (r.savedAddresses.isNotEmpty()) {
            encryptor.encrypt(ShippingAddress.listToJson(r.savedAddresses))
        } else {
            ""
        }
        return CustomerEntity(
            chatId = r.chatId,
            customerCode = r.customerCode,
            fullName = r.fullName.trim(),
            baleUsername = r.baleUsername.trim(),
            mobileEncrypted = mobileEnc,
            landlineEncrypted = landlineEnc,
            primaryAddressEncrypted = primaryAddressEnc,
            savedAddressesEncrypted = savedAddressesEnc,
            birthDateJalali = r.birthDateJalali.trim(),
            leatherPreference = r.leatherPreference.trim(),
            createdAtEpochMs = r.createdAtEpochMs,
            updatedAtEpochMs = r.updatedAtEpochMs
        )
    }

    private fun decryptCustomer(e: CustomerEntity): CustomerRecord {
        val mobileRes = encryptor.decrypt(e.mobileEncrypted)
        val landlineRes = encryptor.decrypt(e.landlineEncrypted)
        val primaryAddrRes = encryptor.decrypt(e.primaryAddressEncrypted)
        val savedAddrRes = encryptor.decrypt(e.savedAddressesEncrypted)
        return CustomerRecord(
            chatId = e.chatId,
            customerCode = e.customerCode,
            fullName = e.fullName,
            baleUsername = e.baleUsername,
            mobile = mobileRes.valueOrEmpty(),
            mobileUnreadable = mobileRes is PiiDecryptResult.Unreadable,
            landline = landlineRes.valueOrEmpty(),
            landlineUnreadable = landlineRes is PiiDecryptResult.Unreadable,
            primaryAddress = if (primaryAddrRes is PiiDecryptResult.Success) {
                ShippingAddress.fromJson(primaryAddrRes.value)
            } else {
                ShippingAddress()
            },
            primaryAddressUnreadable = primaryAddrRes is PiiDecryptResult.Unreadable,
            savedAddresses = if (savedAddrRes is PiiDecryptResult.Success) {
                ShippingAddress.listFromJson(savedAddrRes.value)
            } else {
                emptyList()
            },
            savedAddressesUnreadable = savedAddrRes is PiiDecryptResult.Unreadable,
            birthDateJalali = e.birthDateJalali,
            leatherPreference = e.leatherPreference,
            createdAtEpochMs = e.createdAtEpochMs,
            updatedAtEpochMs = e.updatedAtEpochMs
        )
    }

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

    private fun decryptOrder(e: OrderEntity): OrderRecord {
        val mobileRes = encryptor.decrypt(e.mobileEncrypted)
        val landlineRes = encryptor.decrypt(e.landlineEncrypted)
        val shippingRes = encryptor.decrypt(e.shippingAddressEncrypted)
        return OrderRecord(
            id = e.id,
            orderCode = e.orderCode,
            chatId = e.chatId,
            customerCode = e.customerCode,
            customerName = e.customerName,
            mobile = mobileRes.valueOrEmpty(),
            mobileUnreadable = mobileRes is PiiDecryptResult.Unreadable,
            landline = landlineRes.valueOrEmpty(),
            landlineUnreadable = landlineRes is PiiDecryptResult.Unreadable,
            shippingAddress = if (shippingRes is PiiDecryptResult.Success) {
                ShippingAddress.fromJson(shippingRes.value)
            } else {
                ShippingAddress()
            },
            shippingAddressUnreadable = shippingRes is PiiDecryptResult.Unreadable,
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
    }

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
