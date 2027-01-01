package io.github.mangi.eta.data.provider

import io.github.mangi.eta.agent.model.provider.ProviderUrls
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting

/** 供应商列表健康徽标：只看本机已保存配置，不发网络请求、不读凭据原文。 */
internal enum class ProviderHealth {
    READY,
    MISSING_KEY,
    INVALID_CONFIG,
}

/**
 * @param hasCredential 订阅登录（OAuth）是否已有本机凭据；null 表示调用方未查，
 * 此时不因登录状态降级，避免列表为画徽标去读加密存储。
 */
internal fun ProviderSetting.health(hasCredential: Boolean? = null): ProviderHealth = when {
    !ProviderUrls.isValidHttpBaseUrl(baseUrl) -> ProviderHealth.INVALID_CONFIG
    authMode == ProviderAuthModes.API_KEY && apiKey.isBlank() -> ProviderHealth.MISSING_KEY
    ProviderAuthModes.isOAuth(authMode) && hasCredential == false -> ProviderHealth.MISSING_KEY
    models.none { it.isEnabled } -> ProviderHealth.INVALID_CONFIG
    else -> ProviderHealth.READY
}
