package app.gagachat.transport

import app.gagachat.core.data.repository.NearbyMessageTransport
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class NearbyTransportModule {
    @Binds
    @Singleton
    abstract fun bindNearbyMessageTransport(impl: NearbySessionRunner): NearbyMessageTransport
}
