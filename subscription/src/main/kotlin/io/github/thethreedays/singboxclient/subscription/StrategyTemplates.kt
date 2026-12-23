package io.github.thethreedays.singboxclient.subscription

/** 一键策略组用固定 id，重复点只更新成员，不会堆出一串同名组。 */
object StrategyTemplates {
    const val URLTEST_ID = "a11ce001"
    const val FALLBACK_ID = "fa11bac0"

    fun urltest(nodeIds: List<String>): PolicyGroup =
        PolicyGroup(URLTEST_ID, "自动最快", PolicyGroup.URLTEST, nodeIds)

    fun fallback(nodeIds: List<String>): PolicyGroup =
        PolicyGroup(FALLBACK_ID, "自动故障转移", PolicyGroup.FALLBACK, nodeIds)
}
