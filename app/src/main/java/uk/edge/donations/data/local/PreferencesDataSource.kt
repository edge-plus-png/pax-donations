package uk.edge.donations.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import uk.edge.donations.core.crypto.sha256
import uk.edge.donations.domain.model.DonationAppConfig
import uk.edge.donations.domain.model.DonationPermissionsProfile
import uk.edge.donations.domain.model.DonationReceiptSettings
import uk.edge.donations.domain.model.TerminalUser
import uk.edge.donations.domain.model.TerminalUserRole

private val Context.dataStore by preferencesDataStore(name = "edge_donations_prefs")

class PreferencesDataSource(private val context: Context) {
    private val merchantIdKey = stringPreferencesKey("merchant_id")
    private val merchantNameKey = stringPreferencesKey("merchant_name")
    private val merchantCodeKey = stringPreferencesKey("merchant_code")
    private val terminalAssignmentIdKey = stringPreferencesKey("terminal_assignment_id")
    private val terminalNameKey = stringPreferencesKey("terminal_name")
    private val locationIdKey = stringPreferencesKey("location_id")
    private val locationLabelKey = stringPreferencesKey("location_label")
    private val campaignIdKey = stringPreferencesKey("campaign_id")
    private val campaignLabelKey = stringPreferencesKey("campaign_label")
    private val backOfficeUrlKey = stringPreferencesKey("backoffice_url")
    private val terminalApiKeyKey = stringPreferencesKey("terminal_api_key")
    private val fixedAmountCountKey = intPreferencesKey("fixed_amount_count")
    private val donationAmountsKey = stringPreferencesKey("donation_amounts")
    private val customAmountEnabledKey = booleanPreferencesKey("custom_amount_enabled")
    private val defaultDonationAmountKey = longPreferencesKey("default_donation_amount")
    private val thankYouMessageKey = stringPreferencesKey("thank_you_message")
    private val receiptSettingsKey = stringPreferencesKey("receipt_settings")
    private val permissionsProfileKey = stringPreferencesKey("permissions_profile")
    private val configVersionKey = intPreferencesKey("config_version")
    private val profileVersionKey = intPreferencesKey("profile_version")
    private val processorMidKey = stringPreferencesKey("processor_mid")
    private val processorTidKey = stringPreferencesKey("processor_tid")
    private val supportPinHashKey = stringPreferencesKey("support_pin_hash")
    private val terminalUsersKey = stringPreferencesKey("terminal_users")
    private val lastPositiveZAtKey = longPreferencesKey("last_positive_z_at")
    private val scheduledPositiveZEnabledKey = booleanPreferencesKey("scheduled_positive_z_enabled")
    private val scheduledPositiveZMinutesKey = longPreferencesKey("scheduled_positive_z_minutes")

    val config: Flow<DonationAppConfig> = context.dataStore.data.map { preferences ->
        val fixedAmountCount = (preferences[fixedAmountCountKey] ?: DonationAppConfig.defaultFixedAmountCount)
            .coerceIn(1, DonationAppConfig.defaultFixedAmountCount)
        val donationAmounts = normalizeAmounts(
            amounts = decodeAmounts(preferences[donationAmountsKey]),
            desiredCount = fixedAmountCount,
        )
        DonationAppConfig(
            merchantId = preferences[merchantIdKey].orEmpty(),
            merchantName = preferences[merchantNameKey] ?: DEFAULT_MERCHANT_NAME,
            merchantCode = preferences[merchantCodeKey].orEmpty(),
            terminalAssignmentId = preferences[terminalAssignmentIdKey].orEmpty(),
            terminalName = preferences[terminalNameKey].orEmpty(),
            locationId = preferences[locationIdKey].orEmpty(),
            locationLabel = preferences[locationLabelKey].orEmpty(),
            campaignId = preferences[campaignIdKey].orEmpty(),
            campaignLabel = preferences[campaignLabelKey].orEmpty(),
            backOfficeUrl = preferences[backOfficeUrlKey].orEmpty(),
            terminalApiKey = preferences[terminalApiKeyKey].orEmpty(),
            fixedAmountCount = fixedAmountCount,
            donationAmounts = donationAmounts,
            customAmountEnabled = preferences[customAmountEnabledKey] ?: false,
            defaultDonationAmount = preferences[defaultDonationAmountKey]?.takeIf { it > 0L },
            thankYouMessage = preferences[thankYouMessageKey] ?: DEFAULT_THANK_YOU_MESSAGE,
            receiptSettings = decodeReceiptSettings(preferences[receiptSettingsKey]),
            permissionsProfile = decodePermissionsProfile(preferences[permissionsProfileKey]),
            configVersion = preferences[configVersionKey] ?: 0,
            profileVersion = preferences[profileVersionKey] ?: 0,
            processorMid = preferences[processorMidKey].orEmpty(),
            processorTid = preferences[processorTidKey].orEmpty(),
            supportPinHash = preferences[supportPinHashKey] ?: sha256(DEFAULT_SUPPORT_PIN),
            terminalUsers = decodeTerminalUsers(preferences[terminalUsersKey].orEmpty()),
        )
    }

    val isSetupComplete: Flow<Boolean> = config.map(::hasPublicDonationProfile)
    val isPaired: Flow<Boolean> = config.map(::isPaired)
    val lastPositiveZAt: Flow<Long?> = context.dataStore.data.map { preferences ->
        preferences[lastPositiveZAtKey]?.takeIf { it > 0L }
    }
    val isTerminalReady: Flow<Boolean> = config.map(::hasPublicDonationProfile)

    suspend fun ensureDefaults() {
        context.dataStore.edit { preferences ->
            if (merchantIdKey !in preferences) preferences[merchantIdKey] = ""
            if (preferences[merchantNameKey].isNullOrBlank()) preferences[merchantNameKey] = DEFAULT_MERCHANT_NAME
            if (merchantCodeKey !in preferences) preferences[merchantCodeKey] = ""
            if (terminalAssignmentIdKey !in preferences) preferences[terminalAssignmentIdKey] = ""
            if (terminalNameKey !in preferences) preferences[terminalNameKey] = ""
            if (locationIdKey !in preferences) preferences[locationIdKey] = ""
            if (locationLabelKey !in preferences) preferences[locationLabelKey] = ""
            if (campaignIdKey !in preferences) preferences[campaignIdKey] = ""
            if (campaignLabelKey !in preferences) preferences[campaignLabelKey] = ""
            if (backOfficeUrlKey !in preferences) preferences[backOfficeUrlKey] = ""
            if (terminalApiKeyKey !in preferences) preferences[terminalApiKeyKey] = ""
            if (fixedAmountCountKey !in preferences) preferences[fixedAmountCountKey] = DonationAppConfig.defaultFixedAmountCount
            if (preferences[donationAmountsKey].isNullOrBlank()) {
                preferences[donationAmountsKey] = encodeAmounts(DonationAppConfig.defaultAmounts)
            }
            if (customAmountEnabledKey !in preferences) preferences[customAmountEnabledKey] = false
            if (defaultDonationAmountKey !in preferences) preferences[defaultDonationAmountKey] = 0L
            if (preferences[thankYouMessageKey].isNullOrBlank()) {
                preferences[thankYouMessageKey] = DEFAULT_THANK_YOU_MESSAGE
            }
            if (preferences[receiptSettingsKey].isNullOrBlank()) {
                preferences[receiptSettingsKey] = encodeReceiptSettings(DonationReceiptSettings())
            }
            if (preferences[permissionsProfileKey].isNullOrBlank()) {
                preferences[permissionsProfileKey] = encodePermissionsProfile(DonationPermissionsProfile())
            }
            if (configVersionKey !in preferences) preferences[configVersionKey] = 0
            if (profileVersionKey !in preferences) preferences[profileVersionKey] = 0
            if (processorMidKey !in preferences) preferences[processorMidKey] = ""
            if (processorTidKey !in preferences) preferences[processorTidKey] = ""
            if (preferences[supportPinHashKey].isNullOrBlank()) {
                preferences[supportPinHashKey] = sha256(DEFAULT_SUPPORT_PIN)
            }
            if (preferences[terminalUsersKey].isNullOrBlank()) {
                preferences[terminalUsersKey] = encodeTerminalUsers(emptyList())
            }
            if (lastPositiveZAtKey !in preferences) preferences[lastPositiveZAtKey] = 0L
            if (scheduledPositiveZEnabledKey !in preferences) preferences[scheduledPositiveZEnabledKey] = false
            if (scheduledPositiveZMinutesKey !in preferences) {
                preferences[scheduledPositiveZMinutesKey] = DEFAULT_SCHEDULED_Z_MINUTES.toLong()
            }
        }
    }

    suspend fun readConfig(): DonationAppConfig {
        ensureDefaults()
        return config.first()
    }

    suspend fun updateConfig(updated: DonationAppConfig) {
        context.dataStore.edit { preferences ->
            val normalizedCount = updated.fixedAmountCount.coerceIn(1, DonationAppConfig.defaultFixedAmountCount)
            val normalizedAmounts = normalizeAmounts(
                amounts = updated.donationAmounts,
                desiredCount = normalizedCount,
            )
            preferences[merchantIdKey] = updated.merchantId.trim()
            preferences[merchantNameKey] = updated.merchantName.trim().ifBlank { DEFAULT_MERCHANT_NAME }
            preferences[merchantCodeKey] = updated.merchantCode.trim()
            preferences[terminalAssignmentIdKey] = updated.terminalAssignmentId.trim()
            preferences[terminalNameKey] = updated.terminalName.trim()
            preferences[locationIdKey] = updated.locationId.trim()
            preferences[locationLabelKey] = updated.locationLabel.trim()
            preferences[campaignIdKey] = updated.campaignId.trim()
            preferences[campaignLabelKey] = updated.campaignLabel.trim()
            preferences[backOfficeUrlKey] = updated.backOfficeUrl.trim()
            preferences[terminalApiKeyKey] = updated.terminalApiKey.trim()
            preferences[fixedAmountCountKey] = normalizedCount
            preferences[donationAmountsKey] = encodeAmounts(normalizedAmounts)
            preferences[customAmountEnabledKey] = updated.customAmountEnabled
            preferences[defaultDonationAmountKey] = updated.defaultDonationAmount ?: 0L
            preferences[thankYouMessageKey] = updated.thankYouMessage.trim().ifBlank { DEFAULT_THANK_YOU_MESSAGE }
            preferences[receiptSettingsKey] = encodeReceiptSettings(updated.receiptSettings)
            preferences[permissionsProfileKey] = encodePermissionsProfile(updated.permissionsProfile)
            preferences[configVersionKey] = updated.configVersion
            preferences[profileVersionKey] = updated.profileVersion
            preferences[processorMidKey] = updated.processorMid.trim()
            preferences[processorTidKey] = updated.processorTid.trim()
            preferences[supportPinHashKey] = updated.supportPinHash.ifBlank { sha256(DEFAULT_SUPPORT_PIN) }
            preferences[terminalUsersKey] = encodeTerminalUsers(updated.terminalUsers)
        }
    }

    suspend fun completeInitialSetup(
        ownerName: String,
        adminPin: String,
        donationAmounts: List<Long>,
        fixedAmountCount: Int,
        customAmountEnabled: Boolean,
    ) {
        val current = readConfig()
        updateConfig(
            current.copy(
                merchantName = ownerName.trim().ifBlank { DEFAULT_MERCHANT_NAME },
                fixedAmountCount = fixedAmountCount.coerceIn(1, DonationAppConfig.defaultFixedAmountCount),
                donationAmounts = donationAmounts,
                customAmountEnabled = customAmountEnabled,
                supportPinHash = sha256(adminPin),
            ),
        )
    }

    suspend fun verifyAdminPin(pin: String): Boolean {
        val config = readConfig()
        val pinHash = sha256(pin)
        return if (config.terminalUsers.isNotEmpty()) {
            config.terminalUsers.any { it.pinHash.equals(pinHash, ignoreCase = true) }
        } else {
            pinHash == config.supportPinHash
        }
    }

    suspend fun updateSupportPin(pin: String) {
        context.dataStore.edit { preferences ->
            preferences[supportPinHashKey] = sha256(pin)
        }
    }

    suspend fun hasCustomSupportPin(): Boolean = readConfig().supportPinHash != sha256(DEFAULT_SUPPORT_PIN)

    suspend fun markSetupIncomplete() = Unit

    suspend fun clearPairing() {
        context.dataStore.edit { preferences ->
            preferences[merchantIdKey] = ""
            preferences[merchantNameKey] = DEFAULT_MERCHANT_NAME
            preferences[merchantCodeKey] = ""
            preferences[terminalAssignmentIdKey] = ""
            preferences[terminalNameKey] = ""
            preferences[locationIdKey] = ""
            preferences[locationLabelKey] = ""
            preferences[campaignIdKey] = ""
            preferences[campaignLabelKey] = ""
            preferences[backOfficeUrlKey] = ""
            preferences[terminalApiKeyKey] = ""
            preferences[fixedAmountCountKey] = DonationAppConfig.defaultFixedAmountCount
            preferences[donationAmountsKey] = encodeAmounts(DonationAppConfig.defaultAmounts)
            preferences[customAmountEnabledKey] = false
            preferences[defaultDonationAmountKey] = 0L
            preferences[thankYouMessageKey] = DEFAULT_THANK_YOU_MESSAGE
            preferences[receiptSettingsKey] = encodeReceiptSettings(DonationReceiptSettings())
            preferences[permissionsProfileKey] = encodePermissionsProfile(DonationPermissionsProfile())
            preferences[configVersionKey] = 0
            preferences[profileVersionKey] = 0
            preferences[processorMidKey] = ""
            preferences[processorTidKey] = ""
            preferences[terminalUsersKey] = encodeTerminalUsers(emptyList())
            preferences[lastPositiveZAtKey] = 0L
            preferences[scheduledPositiveZEnabledKey] = false
            preferences[scheduledPositiveZMinutesKey] = DEFAULT_SCHEDULED_Z_MINUTES.toLong()
        }
    }

    suspend fun readLastPositiveZAt(): Long? = context.dataStore.data.first()[lastPositiveZAtKey]?.takeIf { it > 0L }

    suspend fun updateLastPositiveZAt(timestampMillis: Long) {
        context.dataStore.edit { preferences ->
            preferences[lastPositiveZAtKey] = timestampMillis
        }
    }

    suspend fun readScheduledPositiveZEnabled(): Boolean = context.dataStore.data.first()[scheduledPositiveZEnabledKey] ?: false

    suspend fun readScheduledPositiveZMinutes(): Int =
        context.dataStore.data.first()[scheduledPositiveZMinutesKey]?.toInt() ?: DEFAULT_SCHEDULED_Z_MINUTES

    suspend fun updateScheduledPositiveZ(enabled: Boolean, minutesAfterMidnight: Int) {
        context.dataStore.edit { preferences ->
            preferences[scheduledPositiveZEnabledKey] = enabled
            preferences[scheduledPositiveZMinutesKey] = minutesAfterMidnight.toLong()
        }
    }

    fun isPaired(config: DonationAppConfig): Boolean =
        config.merchantCode.isNotBlank() &&
            config.terminalAssignmentId.isNotBlank() &&
            config.backOfficeUrl.isNotBlank() &&
            config.terminalApiKey.isNotBlank()

    fun hasPublicDonationProfile(config: DonationAppConfig): Boolean =
        isPaired(config) &&
            config.merchantName.isNotBlank() &&
            config.fixedAmountCount > 0 &&
            config.donationAmounts.take(config.fixedAmountCount).all { amount -> amount > 0L }

    private fun encodeAmounts(amounts: List<Long>): String = amounts.joinToString(",")

    private fun decodeAmounts(raw: String?): List<Long> = raw
        ?.split(",")
        ?.mapNotNull { it.trim().toLongOrNull() }
        .orEmpty()

    private fun normalizeAmounts(amounts: List<Long>, desiredCount: Int): List<Long> {
        val normalized = amounts
            .map { it.coerceAtLeast(0L) }
            .filter { it > 0L }
            .take(DonationAppConfig.defaultFixedAmountCount)
        val fallback = DonationAppConfig.defaultAmounts
        return (normalized + fallback).take(desiredCount.coerceIn(1, DonationAppConfig.defaultFixedAmountCount))
    }

    private fun encodeReceiptSettings(settings: DonationReceiptSettings): String = JSONObject()
        .put("printEnabled", settings.printEnabled)
        .put("reprintEnabled", settings.reprintEnabled)
        .put("donationReceiptMode", settings.donationReceiptMode)
        .toString()

    private fun decodeReceiptSettings(raw: String?): DonationReceiptSettings {
        val payload = raw?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: return DonationReceiptSettings()
        return DonationReceiptSettings(
            printEnabled = payload.optBoolean("printEnabled", true),
            reprintEnabled = payload.optBoolean("reprintEnabled", true),
            donationReceiptMode = payload.optString("donationReceiptMode", "donation"),
        )
    }

    private fun encodePermissionsProfile(profile: DonationPermissionsProfile): String = JSONObject()
        .put("adminOptionsEnabled", profile.adminOptionsEnabled)
        .put("reportsEnabled", profile.reportsEnabled)
        .put("refundsEnabled", profile.refundsEnabled)
        .put("terminalSettingsEnabled", profile.terminalSettingsEnabled)
        .put("connectivityToolsEnabled", profile.connectivityToolsEnabled)
        .put("syncNowEnabled", profile.syncNowEnabled)
        .put("unpairTerminalEnabled", profile.unpairTerminalEnabled)
        .put("exitAppEnabled", profile.exitAppEnabled)
        .put("receiptSettingsVisible", profile.receiptSettingsVisible)
        .toString()

    private fun decodePermissionsProfile(raw: String?): DonationPermissionsProfile {
        val payload = raw?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: return DonationPermissionsProfile()
        return DonationPermissionsProfile(
            adminOptionsEnabled = payload.optBoolean("adminOptionsEnabled", true),
            reportsEnabled = payload.optBoolean("reportsEnabled", true),
            refundsEnabled = payload.optBoolean("refundsEnabled", false),
            terminalSettingsEnabled = payload.optBoolean("terminalSettingsEnabled", true),
            connectivityToolsEnabled = payload.optBoolean("connectivityToolsEnabled", true),
            syncNowEnabled = payload.optBoolean("syncNowEnabled", true),
            unpairTerminalEnabled = payload.optBoolean("unpairTerminalEnabled", false),
            exitAppEnabled = payload.optBoolean("exitAppEnabled", false),
            receiptSettingsVisible = payload.optBoolean("receiptSettingsVisible", true),
        )
    }

    private fun encodeTerminalUsers(users: List<TerminalUser>): String {
        val array = JSONArray()
        users.forEach { user ->
            array.put(
                JSONObject()
                    .put("id", user.id)
                    .put("name", user.name)
                    .put("role", user.role.name)
                    .put("pinHash", user.pinHash)
                    .put("terminalAccessProfileId", user.terminalAccessProfileId)
                    .put("terminalAccessProfileName", user.terminalAccessProfileName)
                    .put("terminalAccessProfileKind", user.terminalAccessProfileKind),
            )
        }
        return array.toString()
    }

    private fun decodeTerminalUsers(raw: String): List<TerminalUser> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id").trim()
                    val name = item.optString("name").trim()
                    val pinHash = item.optString("pinHash").trim().lowercase()
                    if (id.isBlank() || name.isBlank() || pinHash.isBlank()) continue
                    add(
                        TerminalUser(
                            id = id,
                            name = name,
                            role = runCatching {
                                TerminalUserRole.valueOf(
                                    item.optString("role").ifBlank { TerminalUserRole.USER.name },
                                )
                            }.getOrDefault(TerminalUserRole.USER),
                            pinHash = pinHash,
                            terminalAccessProfileId = item.optString("terminalAccessProfileId").ifBlank { null },
                            terminalAccessProfileName = item.optString("terminalAccessProfileName").ifBlank { null },
                            terminalAccessProfileKind = item.optString("terminalAccessProfileKind").ifBlank { null },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val DEFAULT_SUPPORT_PIN = "1234"
        const val DEFAULT_MERCHANT_NAME = ""
        const val DEFAULT_THANK_YOU_MESSAGE = "Thank you for your support."
        const val DEFAULT_SCHEDULED_Z_MINUTES = 3 * 60
    }
}
