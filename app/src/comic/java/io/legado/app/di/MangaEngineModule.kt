package io.legado.app.di

import io.legado.app.data.repository.manga.engine.DownloadedMangaEngine
import io.legado.app.data.repository.manga.engine.MangaComponents
import io.legado.app.data.repository.manga.engine.LocalMangaEngine
import io.legado.app.data.repository.manga.engine.MangaLocalEngine
import io.legado.app.data.repository.manga.translation.MangaInpaintModelRepository
import io.legado.app.data.repository.manga.translation.MangaLocalInpainter
import io.legado.app.data.repository.manga.translation.MangaOcrModelRepository
import io.legado.app.data.repository.manga.translation.MangaPaddleOcr
import io.legado.app.domain.gateway.MangaInpaintModelGateway
import io.legado.app.domain.gateway.MangaOcrModelGateway
import io.legado.app.domain.gateway.MangaVisionModelGateway
import org.koin.dsl.module

/** 统一版由组件仓库提供已校验的原生库和模型。 */
val mangaEngineModule = module {
    single { MangaOcrModelRepository(get()) }
    single<MangaOcrModelGateway> { get<MangaOcrModelRepository>() }
    single { MangaInpaintModelRepository(get()) }
    single<MangaInpaintModelGateway> { get<MangaInpaintModelRepository>() }
    single { MangaLocalInpainter(get(), get()) }
    single { MangaPaddleOcr(get()) }
    single { MangaComponents(get()) }
    single<MangaVisionModelGateway> { get<MangaComponents>() }
    single<MangaLocalEngine> {
        val components = get<MangaComponents>()
        DownloadedMangaEngine(get(), components, get(), get(),
            LocalMangaEngine(get(), get(), get(), components.detector))
    }
}
