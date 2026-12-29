package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.DriverCandidatePolicy as Driver
import java.util.Locale

/** Bluetooth discovery and the saved list are different sources. Neither is a list of phones. */
internal data class PhoneItem(
    val address: String,
    val name: String,
    val bonded: Boolean,
    val major: Int? = null,
    val deviceClass: Int? = null,
    val type: Int = 0,
    val services: List<String> = emptyList(),
    val proven: Boolean = false,
)

internal object PhonePickerPolicy {
    private const val COMPUTER = 0x0100
    private val accessory = Regex(
        """(?i)(?:\bbuds|\bgalaxy\s*(?:buds|watch|tab|ring|fit)|airpods|headphones|headset|earbuds|earphones|soundbar|speaker|auriculares|altavoz|intercom|\bsmartwatch|\bwatch\b|\bteclado|\bkeyboard|\bmouse\b|\bTV\b|\bcar audio\b)"""
    )
    private val handset = Regex(
        """(?i)(?:\bgalaxy\s*(?:s|z|a|m|f|j|note|xcover|fold|flip)\s*[\dA-Z]|\bs[12]\d\b|\bsm-(?:s|g|a|m|f|n)\d{3}|pixel\s*\d|xiaomi|redmi|oneplus|poco\s+[fxm]\d|moto\s*[eg]\d|tel[eé]fono|m[oó]vil|smartphone)"""
    )

    fun isPhone(device: PhoneItem): Boolean {
        if (device.type == Driver.DEVICE_TYPE_LE) return false
        if (device.proven && device.bonded) return true
        // Samsung may advertise both the Audio Gateway and a receiver profile. A phone class
        // is stronger evidence than a receiver UUID, but a headset class never qualifies.
        if (device.major == Driver.MAJOR_PHONE) return true
        if (device.major == Driver.MAJOR_AUDIO_VIDEO || device.major == COMPUTER ||
            device.major == Driver.MAJOR_WEARABLE || accessory.containsMatchIn(device.name)) return false
        val classification = Driver.classify(
            device.services, device.major != null, device.major ?: 0, device.deviceClass ?: 0, device.type
        )
        return when (classification.verdict) {
            Driver.Verdict.NOT_A_PHONE -> false
            Driver.Verdict.PHONE -> true
            Driver.Verdict.UNKNOWN -> handset.containsMatchIn(device.name)
        }
    }

    /** A radio that still hasn't published its class is offered only behind a separate action. */
    fun unspecified(device: PhoneItem): Boolean =
        !isPhone(device) && device.name.isNotBlank() && device.type != Driver.DEVICE_TYPE_LE &&
            (device.major == null || device.major == 0 || device.major == Driver.MAJOR_UNCATEGORIZED) &&
            !accessory.containsMatchIn(device.name) && Driver.classify(
                device.services, device.major != null, device.major ?: 0, device.deviceClass ?: 0, device.type
            ).verdict == Driver.Verdict.UNKNOWN

    fun phones(
        saved: List<PhoneItem>, visible: List<PhoneItem>, preferred: String?, unknown: Boolean = false
    ): List<PhoneItem> {
        val bonded = saved.associateBy { it.address.uppercase(Locale.ROOT) }
        val fresh = visible.associateBy { it.address.uppercase(Locale.ROOT) }
        return (bonded.keys + fresh.keys).mapNotNull { address ->
            val old = bonded[address]
            val scan = fresh[address]
            if (old == null) scan else old.copy(
                name = old.name.ifBlank { scan?.name.orEmpty() },
                major = old.major?.takeUnless { it == Driver.MAJOR_UNCATEGORIZED || it == 0 } ?: scan?.major ?: old.major,
                deviceClass = old.deviceClass ?: scan?.deviceClass,
                services = old.services.ifEmpty { scan?.services.orEmpty() }
            )
        }.filter { if (unknown) unspecified(it) else isPhone(it) }
            .sortedWith(compareByDescending<PhoneItem> { it.address.equals(preferred, true) }
                .thenByDescending { it.bonded }.thenByDescending { it.proven }
                .thenBy { it.name.lowercase(Locale.ROOT) }.thenBy { it.address })
    }

    fun mayContinue(
        picked: String?, newlyBonded: PhoneItem, initial: Set<String>, inviting: Boolean
    ): Boolean {
        if (!newlyBonded.bonded) return false
        if (picked != null) return newlyBonded.address.equals(picked, true) &&
            (isPhone(newlyBonded) || unspecified(newlyBonded))
        return inviting && newlyBonded.address !in initial && isPhone(newlyBonded)
    }

    fun label(device: PhoneItem): String = device.name.trim().ifBlank { "Teléfono · " + device.address.takeLast(5) }
}
