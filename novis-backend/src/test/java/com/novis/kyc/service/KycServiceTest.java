package com.novis.kyc.service;

import com.novis.audit.service.AuditService;
import com.novis.auth.entity.User;
import com.novis.auth.repository.UserRepository;
import com.novis.common.exception.BadRequestException;
import com.novis.kyc.entity.KycDocument;
import com.novis.kyc.repository.KycDocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class KycServiceTest {

    @Mock private KycDocumentRepository kycDocumentRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuditService auditService;

    private KycService service;
    private User customer;
    private KycDocument doc;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new KycService(kycDocumentRepository, userRepository, auditService);
        customer = User.builder().id(1L).email("c@test.com").kycStatus(User.KycStatus.PENDING).build();
        User admin = User.builder().id(9L).email("admin@test.com").build();
        doc = KycDocument.builder().id(5L).user(customer).status(KycDocument.DocumentStatus.PENDING).build();
        when(kycDocumentRepository.findById(5L)).thenReturn(Optional.of(doc));
        when(userRepository.findById(9L)).thenReturn(Optional.of(admin));
        when(kycDocumentRepository.findByUserId(1L)).thenReturn(List.of(doc));
    }

    @Test
    void approveButtonValueVerifiesTheCustomer() {
        // The admin page sends "APPROVE"; this used to be treated as a rejection.
        service.reviewDocument(5L, "APPROVE", null, 9L);
        assertEquals(KycDocument.DocumentStatus.APPROVED, doc.getStatus());
        assertEquals(User.KycStatus.VERIFIED, customer.getKycStatus());
    }

    @Test
    void olderRejectedUploadDoesNotBlockVerification() {
        KycDocument oldRejected = KycDocument.builder().id(4L).user(customer).status(KycDocument.DocumentStatus.REJECTED).build();
        when(kycDocumentRepository.findByUserId(1L)).thenReturn(List.of(oldRejected, doc));
        service.reviewDocument(5L, "APPROVED", null, 9L);
        assertEquals(User.KycStatus.VERIFIED, customer.getKycStatus());
    }

    @Test
    void rejectNeedsAReasonAndSetsRejected() {
        assertThrows(BadRequestException.class, () -> service.reviewDocument(5L, "REJECT", " ", 9L));
        service.reviewDocument(5L, "REJECT", "Blurry photo", 9L);
        assertEquals(KycDocument.DocumentStatus.REJECTED, doc.getStatus());
        assertEquals(User.KycStatus.REJECTED, customer.getKycStatus());
    }

    @Test
    void documentCannotBeReviewedTwice() {
        service.reviewDocument(5L, "APPROVE", null, 9L);
        assertThrows(BadRequestException.class, () -> service.reviewDocument(5L, "REJECT", "changed my mind", 9L));
    }

    @Test
    void unknownActionIsRejected() {
        assertThrows(BadRequestException.class, () -> service.reviewDocument(5L, "MAYBE", null, 9L));
    }
}
