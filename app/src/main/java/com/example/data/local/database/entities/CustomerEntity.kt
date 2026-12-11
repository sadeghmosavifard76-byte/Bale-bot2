package com.example.data.local.database.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable Room table for customer profiles (Stage 7).
 * Every customer receives a unique readable code (`EC-1001`, `EC-1042`, ...).
 * Mobile, landline, primary address, and saved addresses are stored AES-256-GCM encrypted at rest.
 */
@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["customerCode"], unique = true),
        Index(value = ["updatedAtEpochMs"])
    ]
)
data class CustomerEntity(
    @PrimaryKey val chatId: String,
    val customerCode: String,
    val fullName: String = "",
    val baleUsername: String = "",
    val mobileEncrypted: String = "",
    val landlineEncrypted: String = "",
    val primaryAddressEncrypted: String = "",
    val savedAddressesEncrypted: String = "",
    val birthDateJalali: String = "",
    val leatherPreference: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
