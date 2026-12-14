package payment_gateway_integration.Payment.concurrency;

import com.stripe.exception.StripeException;
import com.stripe.model.Refund;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import payment_gateway_integration.Payment.client.StripeGatewayClient;
import payment_gateway_integration.Payment.dto.request.RefundRequest;
import payment_gateway_integration.Payment.exception.ConflictException;
import payment_gateway_integration.Payment.model.TransferOrder;
import payment_gateway_integration.Payment.model.TransferStatus;
import payment_gateway_integration.Payment.repository.LedgerEntryRepository;
import payment_gateway_integration.Payment.repository.TransferOrderRepository;
import payment_gateway_integration.Payment.service.RefundService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies MongoDB @Version optimistic locking prevents over-refunding when
 * multiple refund requests hit the gateway simultaneously.
 */
@SpringBootTest
class ConcurrencyRefundTest {

    private static final String TEST_TRANSFER_ID = "trf_conc_refund_test";

    @Autowired
    private RefundService refundService;

    @Autowired
    private TransferOrderRepository transferRepository;

    @Autowired
    private LedgerEntryRepository ledgerRepository;

    @MockitoBean
    private StripeGatewayClient stripeClient;

    @BeforeEach
    void setUp() {
        cleanUp();
        TransferOrder order = new TransferOrder();
        order.setId(TEST_TRANSFER_ID);
        order.setSenderName("Alice Walker");
        order.setSenderCountry("United States");
        order.setRecipientName("Kenji Sato");
        order.setRecipientCountry("Japan");
        order.setRecipientBankRefMasked("****8821");
        order.setPurpose("Consulting Invoice");
        order.setSourceCurrency("usd");
        order.setTargetCurrency("jpy");
        order.setSendAmountMinor(10_000L); // $100.00 refundable max
        order.setFeeMinor(65L);
        order.setConvertedSourceMinor(9_935L);
        order.setReceiveAmountMinor(15_250L);
        order.setFxRate(new BigDecimal("153.500000"));
        order.setQuoteExpiresAt(Instant.now().plusSeconds(900));
        order.setRefundedSourceMinor(0L);
        order.setStatus(TransferStatus.PAYOUT_COMPLETED);
        order.setStripePaymentIntentId("pi_conc_100");
        order.setCreatedAt(Instant.now());
        order.setUpdatedAt(Instant.now());
        transferRepository.save(order);
    }

    @AfterEach
    void cleanUp() {
        transferRepository.deleteById(TEST_TRANSFER_ID);
        ledgerRepository.deleteAll(ledgerRepository.findByTransferIdOrderByCreatedAtAsc(TEST_TRANSFER_ID));
    }

    @Test
    void preventsDoubleRefundUnderSimultaneousConcurrentRequests() throws InterruptedException, StripeException {
        Refund mockRefund = mock(Refund.class);
        when(mockRefund.getId()).thenReturn("re_conc_ok");
        when(stripeClient.createRefund(anyString(), anyLong(), anyString(), anyString()))
                .thenReturn(mockRefund);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger conflicts = new AtomicInteger(0);
        AtomicInteger unexpectedErrors = new AtomicInteger(0);

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    // Each thread attempts a $60.00 refund on a $100.00 transfer: at most 1 can succeed!
                    refundService.refundTransfer(TEST_TRANSFER_ID, new RefundRequest(6_000L, "Race check"));
                    successes.incrementAndGet();
                } catch (ConflictException conflict) {
                    conflicts.incrementAndGet();
                } catch (Exception ex) {
                    unexpectedErrors.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        done.await();
        pool.shutdown();

        assertEquals(0, unexpectedErrors.get());
        assertEquals(1, successes.get(), "Exactly one $60 refund must succeed on a $100 transfer");
        assertEquals(threads - 1, conflicts.get());

        TransferOrder after = transferRepository.findById(TEST_TRANSFER_ID).orElseThrow();
        assertEquals(6_000L, after.getRefundedSourceMinor());
        assertEquals(TransferStatus.PARTIALLY_REFUNDED, after.getStatus());
        assertTrue(after.getVersion() >= 1L);
        verify(stripeClient, times(1)).createRefund(anyString(), anyLong(), anyString(), anyString());
    }
}
