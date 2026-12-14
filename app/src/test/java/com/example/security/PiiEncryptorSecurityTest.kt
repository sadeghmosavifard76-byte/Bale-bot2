package com.example.security

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CustomerOrderStore
import com.example.data.local.CustomerRecord
import com.example.data.local.ShippingAddress
import com.example.data.local.database.CharmYarDatabase
import com.example.util.PiiDecryptResult
import com.example.util.PiiEncryptionException
import com.example.util.PiiEncryptor
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PiiEncryptorSecurityTest {

    private lateinit var context: Context
    private lateinit var db: CharmYarDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CharmYarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun keystoreUnavailable_encryptThrowsSpecificException_neverReturnsEmptyOrUsesAutoFallback() {
        // Default constructor on JVM/Robolectric (no AndroidKeyStore, no injected test key)
        val defaultEncryptor = PiiEncryptor()
        try {
            defaultEncryptor.encrypt("09123456789")
            fail("Expected PiiEncryptionException when AndroidKeyStore is unavailable")
        } catch (e: PiiEncryptionException) {
            assertEquals(PiiEncryptor.MANAGER_ERROR_MESSAGE_FA, e.message)
        }

        // Simulated release build: even if a temporary key is passed, release MUST reject it
        val releaseEncryptorNoKey = PiiEncryptor.forReleaseTest()
        try {
            releaseEncryptorNoKey.encrypt("09123456789")
            fail("Expected PiiEncryptionException in release mode when Keystore is unavailable")
        } catch (e: PiiEncryptionException) {
            assertEquals("ذخیره‌ی امن ممکن نشد", e.message)
        }

        val releaseEncryptorWithInjectedKey = PiiEncryptor.forReleaseTest(
            jvmTestKey = PiiEncryptor.generateJvmTestKey()
        )
        try {
            releaseEncryptorWithInjectedKey.encrypt("09123456789")
            fail("Expected PiiEncryptionException when injecting a temporary key in release mode")
        } catch (e: PiiEncryptionException) {
            assertEquals("ذخیره‌ی امن ممکن نشد", e.message)
        }
    }

    @Test
    fun jvmTestKeyConstructorParam_encryptsAndDecryptsCleanly_andEmptyInputHandled() {
        val explicitKey = PiiEncryptor.generateJvmTestKey()
        val encryptor = PiiEncryptor(jvmTestKey = explicitKey)

        // Blank input stays empty without touching cipher
        assertEquals("", encryptor.encrypt(""))
        assertEquals("", encryptor.encrypt("   "))
        assertEquals(PiiDecryptResult.Empty, encryptor.decrypt(""))
        assertEquals(PiiDecryptResult.Empty, encryptor.decrypt(null))

        val mobile = "09129876543"
        val enc1 = encryptor.encrypt(mobile)
        val enc2 = encryptor.encrypt(mobile)

        assertTrue(enc1.startsWith(PiiEncryptor.PREFIX))
        assertNotEquals(mobile, enc1)
        assertNotEquals("Random GCM IV must produce distinct ciphertexts", enc1, enc2)

        val dec1 = encryptor.decrypt(enc1)
        assertEquals(PiiDecryptResult.Success(mobile), dec1)
        assertFalse(dec1.isUnreadable)
        assertEquals(mobile, dec1.displayTextOrEmpty())
    }

    @Test
    fun decryptError_returnsUnreadableStateForUi_neverSilentEmptyString() {
        val keyA = PiiEncryptor.generateJvmTestKey()
        val keyB = PiiEncryptor.generateJvmTestKey()
        val encryptorA = PiiEncryptor(jvmTestKey = keyA)
        val encryptorB = PiiEncryptor(jvmTestKey = keyB)
        val unavailableKeystoreEncryptor = PiiEncryptor.forReleaseTest()

        val cipherText = encryptorA.encrypt("09121112233")

        // 1. Wrong key -> Unreadable ("غیرقابل خواندن")
        val wrongKeyRes = encryptorB.decrypt(cipherText)
        assertTrue(wrongKeyRes is PiiDecryptResult.Unreadable)
        assertEquals("غیرقابل خواندن", wrongKeyRes.displayTextOrEmpty())
        assertTrue(wrongKeyRes.isUnreadable)

        // 2. Corrupted payload -> Unreadable ("غیرقابل خواندن")
        val corruptedRes = encryptorA.decrypt("${PiiEncryptor.PREFIX}not_valid_base64:!!!")
        assertTrue(corruptedRes is PiiDecryptResult.Unreadable)
        assertEquals("غیرقابل خواندن", corruptedRes.displayTextOrEmpty())

        // 3. Keystore unavailable -> Unreadable ("غیرقابل خواندن")
        val noKeystoreRes = unavailableKeystoreEncryptor.decrypt(cipherText)
        assertTrue(noKeystoreRes is PiiDecryptResult.Unreadable)
        assertEquals("غیرقابل خواندن", noKeystoreRes.displayTextOrEmpty())
    }

    @Test
    fun customerAndOrderSaveFailure_preservesPreviousEncryptedValues_neverClearsOrSavesPlaintext_andEmitsManagerNotice() = runBlocking {
        val workingKey = PiiEncryptor.generateJvmTestKey()
        val workingStore = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor(jvmTestKey = workingKey)
        )

        val originalAddress = ShippingAddress(
            province = "تهران",
            city = "تهران",
            streetAddress = "خیابان ولیعصر",
            plaque = "۲۴",
            unit = "۳",
            postalCode = "1987654321"
        )
        val initialCustomer = CustomerRecord(
            chatId = "chat_secure_1",
            customerCode = "EC-5001",
            fullName = "سارا احمدی",
            baleUsername = "sara_ahmadi",
            mobile = "09121234567",
            landline = "02188776655",
            primaryAddress = originalAddress
        )
        workingStore.saveCustomer(initialCustomer)

        // Capture exact raw encrypted columns saved in Room
        val beforeEntity = db.customerDao().getByChatId("chat_secure_1")
        assertNotNull(beforeEntity)
        assertTrue(beforeEntity!!.mobileEncrypted.startsWith(PiiEncryptor.PREFIX))
        assertTrue(beforeEntity.landlineEncrypted.startsWith(PiiEncryptor.PREFIX))
        assertTrue(beforeEntity.primaryAddressEncrypted.startsWith(PiiEncryptor.PREFIX))
        assertFalse(beforeEntity.mobileEncrypted.contains("09121234567"))

        // Now switch to Keystore-unavailable release encryptor on the SAME Room DB
        val brokenKeystoreStore = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor.forReleaseTest()
        )

        // 1. Attempting to update customer with new PII MUST fail, emit manager notice, and keep previous encrypted values
        val customerNoticeDeferred = async { brokenKeystoreStore.securityNoticeEvents.first() }
        try {
            brokenKeystoreStore.saveCustomer(
                initialCustomer.copy(
                    mobile = "09129998877",
                    primaryAddress = originalAddress.copy(streetAddress = "بلوار کشاورز")
                )
            )
            fail("Expected PiiEncryptionException when saving customer without Keystore")
        } catch (e: PiiEncryptionException) {
            assertEquals("ذخیره‌ی امن ممکن نشد", e.message)
        }
        assertEquals("ذخیره‌ی امن ممکن نشد", customerNoticeDeferred.await())

        // Verify Room row is 100% unchanged: previous encrypted values intact, NOT cleared, NOT plaintext
        val afterFailedSaveEntity = db.customerDao().getByChatId("chat_secure_1")!!
        assertEquals(beforeEntity.mobileEncrypted, afterFailedSaveEntity.mobileEncrypted)
        assertEquals(beforeEntity.landlineEncrypted, afterFailedSaveEntity.landlineEncrypted)
        assertEquals(beforeEntity.primaryAddressEncrypted, afterFailedSaveEntity.primaryAddressEncrypted)
        assertEquals(beforeEntity.savedAddressesEncrypted, afterFailedSaveEntity.savedAddressesEncrypted)
        assertFalse(afterFailedSaveEntity.mobileEncrypted.contains("09129998877"))

        // 2. Attempting to create an order when encryption fails MUST fail, emit notice, and insert ZERO rows
        val orderNoticeDeferred = async { brokenKeystoreStore.securityNoticeEvents.first() }
        try {
            brokenKeystoreStore.createOrder(
                chatId = "chat_secure_1",
                customer = initialCustomer,
                productId = "prod_1",
                productTitle = "کیف اداری چرم",
                selectedColor = "عسلی",
                selectedSize = "استاندارد",
                quantity = 1,
                unitPriceToman = 4_200_000L,
                shippingAddress = originalAddress,
                mobile = "09121234567",
                landline = "02188776655"
            )
            fail("Expected PiiEncryptionException when creating order without Keystore")
        } catch (e: PiiEncryptionException) {
            assertEquals("ذخیره‌ی امن ممکن نشد", e.message)
        }
        assertEquals("ذخیره‌ی امن ممکن نشد", orderNoticeDeferred.await())
        assertTrue(
            "Failed order encryption must NOT persist cleared or plaintext order",
            db.orderDao().getByChatIdOnce("chat_secure_1").isEmpty()
        )

        // 3. Reading stored customer via brokenKeystoreStore exposes explicit «غیرقابل خواندن» state for UI
        val unreadableCustomer = brokenKeystoreStore.getCustomer("chat_secure_1")!!
        assertTrue(unreadableCustomer.hasUnreadablePii)
        assertTrue(unreadableCustomer.mobileUnreadable)
        assertTrue(unreadableCustomer.landlineUnreadable)
        assertTrue(unreadableCustomer.primaryAddressUnreadable)
        assertEquals("غیرقابل خواندن", unreadableCustomer.mobileDisplayFa())
        assertEquals("غیرقابل خواندن", unreadableCustomer.landlineDisplayFa())
        assertEquals("غیرقابل خواندن", unreadableCustomer.primaryAddressDisplayFa())

        // 4. Updating non-PII metadata via getOrCreateCustomer must NOT wipe unreadable encrypted columns
        brokenKeystoreStore.getOrCreateCustomer(
            chatId = "chat_secure_1",
            displayName = "سارا احمدی",
            username = "sara_new"
        )
        val stillIntact = workingStore.getCustomer("chat_secure_1")!!
        assertFalse(stillIntact.hasUnreadablePii)
        assertEquals("09121234567", stillIntact.mobile)
        assertEquals("02188776655", stillIntact.landline)
        assertEquals("خیابان ولیعصر", stillIntact.primaryAddress.streetAddress)
    }

    @Test
    fun orderDecryptFailure_exposesUnreadableStateForUi_andRoundTripWorksWithJvmTestKey() = runBlocking {
        val keyA = PiiEncryptor.generateJvmTestKey()
        val keyB = PiiEncryptor.generateJvmTestKey()

        val storeA = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor(jvmTestKey = keyA)
        )
        val storeB = CustomerOrderStore(
            customerDao = db.customerDao(),
            orderDao = db.orderDao(),
            encryptor = PiiEncryptor(jvmTestKey = keyB)
        )

        val address = ShippingAddress(
            province = "اصفهان",
            city = "اصفهان",
            streetAddress = "خیابان چهارباغ",
            plaque = "۱۰",
            postalCode = "8165432109"
        )
        val customer = storeA.saveCustomer(
            CustomerRecord(
                chatId = "chat_ord_1",
                customerCode = "EC-6001",
                fullName = "علی کریمی",
                mobile = "09131112233",
                primaryAddress = address
            )
        )
        val created = storeA.createOrder(
            chatId = "chat_ord_1",
            customer = customer,
            productId = "shoe_1",
            productTitle = "کفش چرم طبیعی",
            selectedColor = "مشکی",
            selectedSize = "42",
            quantity = 1,
            unitPriceToman = 5_500_000L,
            shippingAddress = address,
            mobile = "09131112233",
            landline = "03133445566"
        )

        // Round-trip read with correct key succeeds cleanly
        val okOrder = storeA.getOrdersForChat("chat_ord_1").single()
        assertEquals(created.orderCode, okOrder.orderCode)
        assertFalse(okOrder.hasUnreadablePii)
        assertEquals("09131112233", okOrder.mobileDisplayFa())
        assertEquals("03133445566", okOrder.landlineDisplayFa())
        assertTrue(okOrder.shippingAddressDisplayFa().contains("چهارباغ"))

        // Read with wrong key MUST surface «غیرقابل خواندن» instead of silent ""
        val unreadableOrder = storeB.getOrdersForChat("chat_ord_1").single()
        assertTrue(unreadableOrder.hasUnreadablePii)
        assertTrue(unreadableOrder.mobileUnreadable)
        assertTrue(unreadableOrder.landlineUnreadable)
        assertTrue(unreadableOrder.shippingAddressUnreadable)
        assertEquals("غیرقابل خواندن", unreadableOrder.mobileDisplayFa())
        assertEquals("غیرقابل خواندن", unreadableOrder.landlineDisplayFa())
        assertEquals("غیرقابل خواندن", unreadableOrder.shippingAddressDisplayFa())
    }
}
