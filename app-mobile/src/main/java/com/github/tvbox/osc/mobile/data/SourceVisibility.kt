package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.resource.ResourceLibraryStore
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk

/**
 * 接口给源配的 hide:1 不显示；资源库「管理站点」关掉的也不显示。
 * 管理站点默认全部开启（disabled 集合为空），push 源不参与开关，避免弄坏推送解析。
 */
internal fun List<SourceBean>?.visibleSources(): List<SourceBean> {
    val apiUrl = Hawk.get(HawkConfig.API_URL, "")
    val disabled = ResourceLibraryStore.disabledSiteKeys(apiUrl)
    return orEmpty().filter { bean ->
        bean.hide != 1 && (bean.isPush || bean.key !in disabled)
    }
}
