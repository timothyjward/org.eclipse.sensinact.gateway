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
package org.eclipse.sensinact.northbound.query.dto.result;

import java.util.Map;

import org.eclipse.sensinact.northbound.query.api.AbstractResultDTO;
import org.eclipse.sensinact.northbound.query.api.EResultType;

/**
 * A snapshot or a listing grouped by model package URI and model name, with no repeated names
 */
public class CompactResultDTO extends AbstractResultDTO {

    public Map<String, Map<String, Object>> models;

    public CompactResultDTO() {
        this(EResultType.SNAPSHOT_COMPACT);
    }

    public CompactResultDTO(EResultType type) {
        super(type);
    }
}
