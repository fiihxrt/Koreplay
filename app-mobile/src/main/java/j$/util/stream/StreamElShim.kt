package `j$`.util.stream

import java.util.stream.Collectors
import java.util.stream.Stream

/**
 * VPM 模块按低 minSdk + core library desugaring 编译时，Stream.toList()
 * 被改写为 j$.util.stream.Stream$-EL.toList。宿主 minSdk 26，AGP 不会把
 * desugar 运行时打进 APK（stream 系统已有），模块运行时就 NoClassDefFoundError。
 * 这里补同名垫片；Mihomo dex 实测只引用这一个 j$ 方法。
 */
object `Stream$-EL` {
    @JvmStatic
    fun <T> toList(stream: Stream<T>): MutableList<T> = stream.collect(Collectors.toList())
}
