package io.casehub.qhorus.runtime.dispatch;

import io.casehub.qhorus.api.dispatch.ChannelDispatchService;
import io.casehub.qhorus.api.dispatch.ChannelLifecycleService;
import io.casehub.qhorus.api.dispatch.ChannelQueryService;
import io.casehub.qhorus.api.dispatch.ServerMode;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class DefaultDispatchServiceProducers {

    @Produces
    @DefaultBean
    @ApplicationScoped
    public ChannelLifecycleService channelLifecycleService(@ServerMode ChannelLifecycleService serverImpl) {
        return serverImpl;
    }

    @Produces
    @DefaultBean
    @ApplicationScoped
    public ChannelDispatchService channelDispatchService(@ServerMode ChannelDispatchService serverImpl) {
        return serverImpl;
    }

    @Produces
    @DefaultBean
    @ApplicationScoped
    public ChannelQueryService channelQueryService(@ServerMode ChannelQueryService serverImpl) {
        return serverImpl;
    }
}
