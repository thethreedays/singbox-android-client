package io.github.thethreedays.singboxclient.subscription

/**
 * 一键拦截只动这三份托管规则集。用户自己加的规则集标签不在这里，开关不会删它们。
 */
object WebContentBlocking {
    val tags: Set<String> = RuleSetPresets.webBlock.map { it.tag }.toSet()

    fun enabled(ruleSets: List<StoredRuleSet>): Boolean =
        tags.all { tag -> ruleSets.any { it.tag == tag && it.fileName != null } }

    fun missing(ruleSets: List<StoredRuleSet>): List<RuleSetPresets.Suggestion> =
        RuleSetPresets.webBlock.filter { preset -> ruleSets.none { it.tag == preset.tag && it.fileName != null } }

    fun managed(ruleSets: List<StoredRuleSet>): List<StoredRuleSet> =
        ruleSets.filter { it.tag in tags }
}
