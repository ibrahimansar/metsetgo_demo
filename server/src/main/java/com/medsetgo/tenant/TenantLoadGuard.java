package com.medsetgo.tenant;

import com.medsetgo.api.error.ApiErrors;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostLoadEvent;
import org.hibernate.event.spi.PostLoadEventListener;
import org.springframework.stereotype.Component;

/**
 * The second wall between customers.
 *
 * {@code @TenantId} makes Hibernate filter every query, but a load by primary
 * key ({@code findById}, {@code em.find}) is not a query and is not filtered:
 * anyone holding another customer's case id could open it. This listener sees
 * every entity Hibernate materialises and refuses one that belongs to another
 * customer, so the leak cannot come back through a repository method someone
 * adds later.
 */
@Component
public class TenantLoadGuard implements PostLoadEventListener {

    private final EntityManagerFactory entityManagerFactory;

    public TenantLoadGuard(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    @PostConstruct
    void register() {
        SessionFactoryImplementor sessionFactory = entityManagerFactory.unwrap(SessionFactoryImplementor.class);
        sessionFactory.getServiceRegistry().getService(EventListenerRegistry.class)
                .appendListeners(EventType.POST_LOAD, this);
    }

    @Override
    public void onPostLoad(PostLoadEvent event) {
        if (event.getEntity() instanceof TenantOwned owned
                && !TenantContext.current().equals(owned.getTenantId())) {
            // Indistinguishable from a row that does not exist, on purpose.
            throw new ApiErrors.NotFound("Not found");
        }
    }
}
