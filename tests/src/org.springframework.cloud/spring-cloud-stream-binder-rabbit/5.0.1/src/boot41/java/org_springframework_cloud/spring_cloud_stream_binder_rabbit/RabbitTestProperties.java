/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package org_springframework_cloud.spring_cloud_stream_binder_rabbit;

import org.springframework.boot.rabbitmq.autoconfigure.RabbitProperties;

final class RabbitTestProperties {
    private RabbitTestProperties() {
    }

    static RabbitProperties create() {
        return new RabbitProperties();
    }
}
