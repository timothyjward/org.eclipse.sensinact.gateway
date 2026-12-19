/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
*
* Contributors:
*   Kentyou - initial implementation
**********************************************************************/
package org.eclipse.sensinact.core.twin.impl;

import org.eclipse.emf.common.notify.Adapter;
import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.ecore.util.EContentAdapter;
import org.eclipse.sensinact.core.impl.snapshot.ProviderSnapshotImpl;
import org.eclipse.sensinact.model.core.provider.Provider;

/**
 * Holds the full snapshot of a provider (every service and resource, with values and metadata) until anything in the
 * provider changes. It is attached to the provider, so it goes with it. Only the gateway thread reads, fills or drops
 * it: the snapshot it holds is sealed, and can be shared by the requests that read it.
 */
final class ProviderSnapshotCache extends EContentAdapter {

    private ProviderSnapshotImpl snapshot;

    /** The generation of the models when the snapshot was taken: a new resource of the model is not notified */
    private long modelGeneration;

    /**
     * Gets the cache of a provider
     *
     * @param provider the provider
     * @return its cache, attached to it when it had none
     */
    static ProviderSnapshotCache of(final Provider provider) {
        for (Adapter adapter : provider.eAdapters()) {
            if (adapter instanceof ProviderSnapshotCache cache) {
                return cache;
            }
        }
        final ProviderSnapshotCache cache = new ProviderSnapshotCache();
        provider.eAdapters().add(cache);
        return cache;
    }

    /**
     * @param modelGeneration the current generation of the models
     * @return the full snapshot, or <code>null</code> if there is none for this generation
     */
    ProviderSnapshotImpl get(final long modelGeneration) {
        return snapshot != null && this.modelGeneration == modelGeneration ? snapshot : null;
    }

    /**
     * @param snapshot        the sealed full snapshot of the provider
     * @param modelGeneration the generation of the models when it was taken
     */
    void put(final ProviderSnapshotImpl snapshot, final long modelGeneration) {
        this.snapshot = snapshot;
        this.modelGeneration = modelGeneration;
    }

    @Override
    public void notifyChanged(final Notification notification) {
        // Follows the contents, so that a change of a service, a value or a metadata is seen here
        super.notifyChanged(notification);
        if (!notification.isTouch()) {
            snapshot = null;
        }
    }

    @Override
    public boolean isAdapterForType(final Object type) {
        return type == ProviderSnapshotCache.class;
    }
}
