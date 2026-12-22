/*
 * Copyright and related rights waived via CC0
 *
 * You should have received a copy of the CC0 legalcode along with this
 * work. If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */
package netty;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.ResourceLeakDetector;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/// Netty's leak-aware classes look up their own methods by name in their static initializers, to
/// hide those frames from leak reports. Without reflection metadata the lookup throws and every
/// later use of the class fails.
public class LeakAwareByteBufTest {
    @Test
    void recordsAccessesToATrackedBuffer() {
        ResourceLeakDetector.Level previous = ResourceLeakDetector.getLevel();
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID);
        try {
            ByteBuf buffer = UnpooledByteBufAllocator.DEFAULT.directBuffer(Integer.BYTES);
            Assertions.assertEquals("AdvancedLeakAwareByteBuf", buffer.getClass().getSimpleName());

            buffer.writeInt(42);
            Assertions.assertSame(buffer, ReferenceCountUtil.touch(buffer, "read by test"));
            Assertions.assertEquals(42, buffer.readInt());
            Assertions.assertTrue(ReferenceCountUtil.release(buffer));
            Assertions.assertEquals(0, buffer.refCnt());
        } finally {
            ResourceLeakDetector.setLevel(previous);
        }
    }
}
