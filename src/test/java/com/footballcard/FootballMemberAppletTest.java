package com.footballcard;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit test kiem thu toan bo chuc nang cua FootballMemberApplet tren jCardSim.
 */
public class FootballMemberAppletTest {

    private SmartCardService card;

    @BeforeEach
    void setUp() {
        card = new SmartCardService();
        card.insertNewSimulatedCard();
    }

    @Test
    void testPinAuthLockAndPukUnblock() throws Exception {
        // Nhap sai 3 lan -> khoa the
        assertThrows(SmartCardService.CardException.class, () -> card.verifyPin("000000"));
        assertThrows(SmartCardService.CardException.class, () -> card.verifyPin("111111"));
        SmartCardService.CardException lockedEx = assertThrows(
                SmartCardService.CardException.class, () -> card.verifyPin("222222"));
        assertEquals(CardConstants.SW_CARD_LOCKED & 0xFFFF, lockedEx.sw);

        CardModels.CardSummary s1 = card.getSummary();
        assertTrue(s1.locked);
        assertEquals(0, s1.pinTriesRemaining);

        // Mo khoa bang PUK mac dinh 888888 va dat PIN moi 654321
        card.unblockPinWithPuk("888888", "654321");
        card.verifyPin("654321");
        assertTrue(card.isPinVerifiedSession());
        assertFalse(card.getSummary().locked);
    }

    @Test
    void testChangePinWithOldPinVerification() throws Exception {
        // Sai PIN cu -> khong cho doi va tru so lan thu
        assertThrows(SmartCardService.CardException.class, () -> card.changePin("000000", "654321"));
        assertEquals(2, card.getSummary().pinTriesRemaining);

        // Doi PIN thanh cong voi PIN cu dung
        card.changePin("123456", "654321");
        assertTrue(card.isPinVerifiedSession());
        assertEquals(CardConstants.PIN_TRY_LIMIT, card.getSummary().pinTriesRemaining);

        // PIN cu khong con hieu luc, PIN moi hoat dong
        assertThrows(SmartCardService.CardException.class, () -> card.verifyPin("123456"));
        card.verifyPin("654321");
        assertTrue(card.isPinVerifiedSession());

        // Rut the va dua lai vao dau doc -> phai giu nguyen PIN moi va yeu cau nhap lai PIN
        card.ejectCard();
        assertFalse(card.isCardInserted());
        assertFalse(card.insertOrReinsertCard()); // false = dua lai the cu
        assertFalse(card.isPinVerifiedSession());
        assertThrows(SmartCardService.CardException.class, () -> card.verifyPin("123456"));
        card.verifyPin("654321");
        assertTrue(card.isPinVerifiedSession());
    }

    @Test
    void testChangePukAndUnblockWithNewPuk() throws Exception {
        // Sai PUK cu -> nem SW_WRONG_PUK va tru so lan thu PUK
        SmartCardService.CardException wrongPuk = assertThrows(
                SmartCardService.CardException.class, () -> card.changePuk("00000000", "99999999"));
        assertEquals(CardConstants.SW_WRONG_PUK & 0xFFFF, wrongPuk.sw);
        assertEquals(CardConstants.PUK_TRY_LIMIT - 1, card.getSummary().pukTriesRemaining);

        // Doi PUK thanh cong -> reset so lan thu PUK ve 5
        card.changePuk("888888", "99999999");
        assertEquals(CardConstants.PUK_TRY_LIMIT, card.getSummary().pukTriesRemaining);

        // Khoa the, thu mo khoa bang PUK cu -> that bai
        card.lockCardEmergency();
        assertTrue(card.getSummary().locked);
        assertThrows(SmartCardService.CardException.class, () -> card.unblockPinWithPuk("888888", "246810"));

        // Mo khoa bang PUK moi -> thanh cong va xac thuc duoc PIN moi
        card.unblockPinWithPuk("99999999", "246810");
        card.verifyPin("246810");
        assertTrue(card.isPinVerifiedSession());
        assertFalse(card.getSummary().locked);
    }

    @Test
    void testAesEncryptedPersonalInfo() throws Exception {
        card.verifyPin("123456");

        CardModels.MemberInfo input = new CardModels.MemberInfo(
                "FC-2026-0001", "uid_abc123", "Nguyen Van A", "0912345678", "15/08/2002", "FC Bach Khoa"
        );
        card.savePersonalInfo(input);

        // Ban ma AES khong duoc chua plaintext
        String cipherHex = card.readEncryptedPersonalInfoHex();
        assertNotNull(cipherHex);
        assertFalse(cipherHex.contains("Nguyen"));

        // Doc va giai ma phai khop 100%
        CardModels.MemberInfo decoded = card.readPersonalInfo();
        assertEquals("FC-2026-0001", decoded.cardId);
        assertEquals("uid_abc123", decoded.firebaseUid);
        assertEquals("Nguyen Van A", decoded.fullName);
        assertEquals("0912345678", decoded.phoneNumber);
        assertEquals("FC Bach Khoa", decoded.teamName);
    }

    @Test
    void testValidatePhoneAndDateOfBirth() throws Exception {
        card.verifyPin("123456");

        // SDT khong hop le (thieu so, sai dau so, chua chu)
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "09123", "15/08/2002", "FC")));
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "0123456789", "15/08/2002", "FC")));
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "091234567a", "15/08/2002", "FC")));

        // Ngay sinh khong hop le (sai dinh dang, ngay khong ton tai 31/02, 29/02 nam khong nhuan, tuong lai)
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "0912345678", "2002-08-15", "FC")));
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "0912345678", "31/02/2002", "FC")));
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "0912345678", "29/02/2001", "FC")));
        assertThrows(SmartCardService.CardException.class, () -> card.savePersonalInfo(
                new CardModels.MemberInfo("FC-1", "", "Test", "0912345678", "01/01/2099", "FC")));

        // Hop le (nam nhuan 29/02/2000 va +84)
        card.savePersonalInfo(new CardModels.MemberInfo("FC-1", "", "Test", "+84912345678", "29/02/2000", "FC"));
        assertEquals("+84912345678", card.readPersonalInfo().phoneNumber);
        assertEquals("29/02/2000", card.readPersonalInfo().dateOfBirth);
    }

    @Test
    void testTopUpPayLoyaltyRedeemAndHistory() throws Exception {
        card.verifyPin("123456");
        card.topUp(1_000_000);
        assertEquals(1_000_000, card.getSummary().balance);

        // Thanh toan 350.000 VND tien san -> cong 35 diem (hang Dong: 1 diem / 10.000)
        CardModels.PayResult payRes = card.pay(350_000, CardConstants.TX_PAY_BOOKING, "BK001");
        assertEquals(35, payRes.earnedPoints);
        assertEquals(650_000, payRes.newBalance);
        assertNotNull(payRes.rsaSignatureBase64);

        // Doi qua 20 diem -> con 15 diem
        int remainPts = card.redeemReward(20);
        assertEquals(15, remainPts);

        // Kiem tra lich su luu tren the (3 giao dich: doi qua, thanh toan, nap tien)
        List<CardModels.CardTxRecord> history = card.getOnCardTxHistory();
        assertEquals(3, history.size());
        assertEquals(CardConstants.TX_REDEEM_GIFT, history.get(0).type);
        assertEquals(CardConstants.TX_PAY_BOOKING, history.get(1).type);
        assertEquals(CardConstants.TX_TOP_UP, history.get(2).type);
    }

    @Test
    void testRsaCardAuthenticity() throws Exception {
        assertTrue(card.verifyCardAuthenticity());
    }

    @Test
    void testEepromPersistenceAcrossAppRestarts() throws Exception {
        Path tempFile = Files.createTempFile("footballcard-test-", ".eeprom");
        Files.deleteIfExists(tempFile);
        try {
            // Phien 1: Tao the, doi PIN & PUK, luu thong tin AES, nap tien, thanh toan
            SmartCardService session1 = new SmartCardService();
            session1.setStoragePath(tempFile);
            assertTrue(session1.insertOrReinsertCard()); // tao the moi

            session1.changePin("123456", "654321");
            session1.changePuk("888888", "99998888");
            session1.savePersonalInfo(new CardModels.MemberInfo(
                    "FC-2026-9999", "uid_persist", "Tran Van B", "0988777666", "01/01/2000", "FC Ha Noi"
            ));
            session1.topUp(1_000_000);
            CardModels.PayResult payRes = session1.pay(300_000, CardConstants.TX_PAY_BOOKING, "BK-PERSIST");
            String pubKeyBefore = session1.getCardRsaPublicKeyBase64();
            session1.ejectCard();

            // Phien 2: Mo phong tat han chuong trinh va khoi dong lai voi SmartCardService moi
            SmartCardService session2 = new SmartCardService();
            session2.setStoragePath(tempFile);
            assertFalse(session2.insertOrReinsertCard()); // nap lai tu file EEPROM, khong tao moi
            assertFalse(session2.isPinVerifiedSession());

            // PIN mac dinh cu phai bi tu choi, PIN moi phai hoat dong
            assertThrows(SmartCardService.CardException.class, () -> session2.verifyPin("123456"));
            session2.verifyPin("654321");
            assertTrue(session2.isPinVerifiedSession());

            // Kiem tra toan bo du lieu EEPROM: so du, diem, tong chi tieu, lich su, AES, RSA, PUK
            CardModels.CardSummary summary = session2.getSummary();
            assertEquals(700_000, summary.balance);
            assertEquals(payRes.earnedPoints, summary.loyaltyPoints);
            assertEquals(300_000, summary.totalSpent);
            assertEquals(2, session2.getOnCardTxHistory().size());

            CardModels.MemberInfo loadedInfo = session2.readPersonalInfo();
            assertEquals("FC-2026-9999", loadedInfo.cardId);
            assertEquals("Tran Van B", loadedInfo.fullName);
            assertEquals("FC Ha Noi", loadedInfo.teamName);

            assertEquals(pubKeyBefore, session2.getCardRsaPublicKeyBase64());
            assertTrue(session2.verifyCardAuthenticity());

            // PUK moi van hoat dong sau khi khoi dong lai
            session2.lockCardEmergency();
            assertThrows(SmartCardService.CardException.class, () -> session2.unblockPinWithPuk("888888", "112233"));
            session2.unblockPinWithPuk("99998888", "112233");
            session2.verifyPin("112233");
            assertTrue(session2.isPinVerifiedSession());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    void testAdminBatchIssueLockUnlockAndSwitchCard() throws Exception {
        Path tempDir = Files.createTempDirectory("footballcard-admin-test-");
        try {
            // 1. Cap the hang loat cho 3 nguoi dung voi PIN & so du khoi tao rieng
            Path f1 = SmartCardService.getCardFilePath(tempDir, "FC-2026-0001");
            Path f2 = SmartCardService.getCardFilePath(tempDir, "FC-2026-0002");
            Path f3 = SmartCardService.getCardFilePath(tempDir, "FC-2026-0003");

            SmartCardService.IssuedCardResult r1 = SmartCardService.issueCardForUser(
                    new CardModels.MemberInfo("FC-2026-0001", "u1", "User One", "0912345601", "01/01/2000", "FC 1"),
                    "111111", 100_000, f1);
            SmartCardService.IssuedCardResult r2 = SmartCardService.issueCardForUser(
                    new CardModels.MemberInfo("FC-2026-0002", "u2", "User Two", "0912345602", "02/02/2000", "FC 2"),
                    "111111", 250_000, f2);
            SmartCardService.IssuedCardResult r3 = SmartCardService.issueCardForUser(
                    new CardModels.MemberInfo("FC-2026-0003", "u3", "User Three", "0912345603", "03/03/2000", "FC 3"),
                    "111111", 500_000, f3);

            assertTrue(Files.isRegularFile(f1));
            assertTrue(Files.isRegularFile(f2));
            assertTrue(Files.isRegularFile(f3));
            assertNotEquals(r1.rsaPublicKeyBase64, r2.rsaPublicKeyBase64);
            assertEquals(250_000, r2.summary.balance);

            // 2. Admin khoa the #2 -> trang thai locked = true
            assertTrue(SmartCardService.lockCardFileOnDisk(f2));
            assertTrue(SmartCardService.readSummaryFromDisk(f2).locked);

            // 3. Admin mo khoa the #2 bang PUK mac dinh 888888 va dat PIN moi 222222
            assertTrue(SmartCardService.unlockCardFileOnDisk(f2, "888888", "222222"));
            assertFalse(SmartCardService.readSummaryFromDisk(f2).locked);

            // 4. Nap the #2 va the #3 vao dau doc POS bang switchCardFile
            SmartCardService pos = new SmartCardService();
            pos.switchCardFile(f2);
            pos.verifyPin("222222");
            assertEquals("User Two", pos.readPersonalInfo().fullName);
            assertEquals(250_000, pos.getSummary().balance);

            pos.switchCardFile(f3);
            assertFalse(pos.isPinVerifiedSession());
            pos.verifyPin("111111");
            assertEquals("User Three", pos.readPersonalInfo().fullName);
            assertEquals(500_000, pos.getSummary().balance);
        } finally {
            try (var s = Files.list(tempDir)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void testReplaceLostCardPreservesBalancePointsTierAndLocksOld() throws Exception {
        Path tempDir = Files.createTempDirectory("footballcard-replace-test-");
        try {
            // 1. Tao the cu va phat sinh giao dich (nap 3.000.000, chi 2.200.000 -> so du 800.000, hang Bac)
            Path oldPath = SmartCardService.getCardFilePath(tempDir, "FC-2026-0010");
            SmartCardService oldCard = new SmartCardService();
            oldCard.setStoragePath(oldPath);
            oldCard.insertNewSimulatedCard();
            oldCard.verifyPin("123456");
            oldCard.savePersonalInfo(new CardModels.MemberInfo(
                    "FC-2026-0010", "uid_lost", "Le Van C", "0912345678", "10/10/1999", "FC Lost"));
            oldCard.topUp(3_000_000);
            oldCard.pay(2_200_000, CardConstants.TX_PAY_BOOKING, "BK-OLD");
            CardModels.CardSummary oldBefore = oldCard.getSummary();
            String oldPubKey = oldCard.getCardRsaPublicKeyBase64();
            assertEquals(800_000, oldBefore.balance);
            assertEquals(CardConstants.TIER_SILVER, oldBefore.tierCode);
            oldCard.ejectCard();

            // 2. Admin cap lai the moi thay the the mat (chuyen so du, diem, tong chi tieu & khoa the cu)
            Path newPath = SmartCardService.getCardFilePath(tempDir, "FC-2026-0011");
            CardModels.MemberInfo newInfo = new CardModels.MemberInfo(
                    "FC-2026-0011", "uid_lost", "Le Van C", "0912345678", "10/10/1999", "FC Lost");
            SmartCardService.IssuedCardResult replaced = SmartCardService.replaceLostCardForUser(
                    oldPath, newInfo, "654321", 0, 0, 0, newPath);

            // The cu phai bi khoa vinh vien
            assertTrue(SmartCardService.readSummaryFromDisk(oldPath).locked);

            // The moi co khoa RSA moi nhung giu nguyen so du, diem, tong chi tieu va hang Bac
            assertNotEquals(oldPubKey, replaced.rsaPublicKeyBase64);
            assertEquals(800_000, replaced.summary.balance);
            assertEquals(oldBefore.loyaltyPoints, replaced.summary.loyaltyPoints);
            assertEquals(2_200_000, replaced.summary.totalSpent);
            assertEquals(CardConstants.TIER_SILVER, replaced.summary.tierCode);
            assertFalse(replaced.summary.locked);

            // Mo the moi bang PIN moi 654321 va kiem tra thong tin AES
            SmartCardService verifyNew = new SmartCardService();
            verifyNew.switchCardFile(newPath);
            verifyNew.verifyPin("654321");
            assertEquals("FC-2026-0011", verifyNew.readPersonalInfo().cardId);
            assertEquals("Le Van C", verifyNew.readPersonalInfo().fullName);

            // Kiem tra migrateStoragePath
            Path migrated = SmartCardService.getCardFilePath(tempDir, "FC-2026-0012");
            verifyNew.migrateStoragePath(migrated, true);
            assertTrue(Files.isRegularFile(migrated));
            assertFalse(Files.isRegularFile(newPath));
        } finally {
            try (var s = Files.list(tempDir)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void testAvatarCompressionChunkingEncryptionAndPersistence() throws Exception {
        // 1. Tao anh mau 300x200 va nen ve <= 6128 bytes
        BufferedImage sample = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = sample.createGraphics();
        g2.setColor(new Color(0x1E3A8A));
        g2.fillRect(0, 0, 300, 200);
        g2.setColor(new Color(0xF59E0B));
        g2.fillOval(75, 25, 150, 150);
        g2.dispose();

        byte[] compressed = SmartCardService.compressAvatar(sample);
        assertTrue(compressed.length > 100);
        assertTrue(compressed.length <= CardConstants.MAX_AVATAR_PLAIN_LEN);

        // 2. Chua xac thuc PIN -> khong cho ghi/doc anh
        assertThrows(SmartCardService.CardException.class, () -> card.saveAvatar(compressed));
        assertThrows(SmartCardService.CardException.class, () -> card.readAvatar());

        // 3. Ghi anh qua nhieu goi APDU, luu xuong file .eeprom (FBC2) va khoi dong lai
        Path tempFile = Files.createTempFile("footballcard-avatar-", ".eeprom");
        Files.deleteIfExists(tempFile);
        try {
            SmartCardService s1 = new SmartCardService();
            s1.setStoragePath(tempFile);
            s1.insertNewSimulatedCard();
            s1.verifyPin("123456");
            s1.saveAvatar(compressed);
            assertArrayEquals(compressed, s1.readAvatar());
            s1.ejectCard();

            // Mo lai o phien moi -> bat buoc nhap PIN, sau do doc khop 100% tung byte anh
            SmartCardService s2 = new SmartCardService();
            s2.setStoragePath(tempFile);
            assertFalse(s2.insertOrReinsertCard());
            assertThrows(SmartCardService.CardException.class, () -> s2.readAvatar());
            s2.verifyPin("123456");
            assertArrayEquals(compressed, s2.readAvatar());

            // Xoa anh tren the
            s2.saveAvatar(null);
            assertEquals(0, s2.readAvatar().length);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    void testAdminReadAndEditMemberProfilePreservesPinAndBalance() throws Exception {
        Path tempDir = Files.createTempDirectory("footballcard-admin-edit-");
        try {
            Path cardPath = SmartCardService.getCardFilePath(tempDir, "FC-2026-0099");
            CardModels.MemberInfo orig = new CardModels.MemberInfo(
                    "FC-2026-0099", "uid_99", "Pham Van Cuong", "0912345678", "12/05/1998", "FC Cu");
            SmartCardService.IssuedCardResult issued = SmartCardService.issueCardForUser(orig, "654321", 750_000, cardPath);

            // Admin doc ho so truc tiep tu EEPROM (khong can PIN cua chu the)
            SmartCardService.AdminCardProfile loaded = SmartCardService.adminReadProfileFromDisk(cardPath);
            assertNotNull(loaded);
            assertEquals("Pham Van Cuong", loaded.memberInfo.fullName);
            assertEquals("FC Cu", loaded.memberInfo.teamName);
            assertEquals(750_000, loaded.summary.balance);

            // Admin sua thong tin + gan anh dai dien moi -> ma hoa AES luu vao the
            BufferedImage img = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = img.createGraphics();
            g2.setColor(new Color(0x059669));
            g2.fillRect(0, 0, 120, 120);
            g2.dispose();
            byte[] avatarBytes = SmartCardService.compressAvatar(img);

            CardModels.MemberInfo edited = new CardModels.MemberInfo(
                    "FC-2026-0099", "uid_99", "Pham Van Cuong (Moi)", "0987654321", "15/06/1999", "FC Moi");
            SmartCardService.adminSaveProfileToDisk(cardPath, edited, avatarBytes, true);

            // Chu the quet lai the -> van phai nhap dung PIN 654321, thay thong tin + anh moi & giu nguyen so du + RSA key
            SmartCardService pos = new SmartCardService();
            pos.switchCardFile(cardPath);
            assertThrows(SmartCardService.CardException.class, pos::readPersonalInfo);
            pos.verifyPin("654321");
            CardModels.MemberInfo readByHolder = pos.readPersonalInfo();
            assertEquals("Pham Van Cuong (Moi)", readByHolder.fullName);
            assertEquals("0987654321", readByHolder.phoneNumber);
            assertEquals("15/06/1999", readByHolder.dateOfBirth);
            assertEquals("FC Moi", readByHolder.teamName);
            assertArrayEquals(avatarBytes, pos.readAvatar());
            assertEquals(750_000, pos.getSummary().balance);
            assertEquals(issued.rsaPublicKeyBase64, pos.getCardRsaPublicKeyBase64());
        } finally {
            try (var s = Files.list(tempDir)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void testNewCardDefaultPinPukAndFirstLoginMandatoryChange() throws Exception {
        Path tempDir = Files.createTempDirectory("footballcard-first-login-");
        try {
            // 1. Cap the moi voi PIN mac dinh 123456 & PUK mac dinh 888888
            Path cardPath = SmartCardService.getCardFilePath(tempDir, "FC-2026-0100");
            CardModels.MemberInfo info = new CardModels.MemberInfo(
                    "FC-2026-0100", "uid_100", "Nguyen Van Moi", "0912345678", "15/08/2001", "FC Tan Binh");
            SmartCardService.IssuedCardResult issued = SmartCardService.issueCardForUser(info, "123456", 200_000, cardPath);
            assertTrue(issued.summary.mustChangePin);
            assertTrue(issued.summary.mustChangePuk);
            assertTrue(issued.summary.requiresFirstLoginChange());

            // 2. Dang nhap lan dau tren dau doc POS: co bat buoc doi PIN & PUK van duoc giu tu EEPROM (FBC3)
            SmartCardService pos = new SmartCardService();
            pos.switchCardFile(cardPath);
            pos.verifyPin("123456");
            CardModels.CardSummary sFirst = pos.getSummary();
            assertTrue(sFirst.mustChangePin);
            assertTrue(sFirst.mustChangePuk);
            assertTrue(sFirst.requiresFirstLoginChange());

            // Neu nguoi dung bam Huy -> resetPinSession khoa ngay quyen doc thong tin tren chip
            pos.resetPinSession();
            assertFalse(pos.isPinVerifiedSession());
            assertThrows(SmartCardService.CardException.class, pos::readPersonalInfo);

            // Dang nhap lai bang PIN mac dinh 123456
            pos.verifyPin("123456");

            // Khong cho giu nguyen PIN cu, PUK cu hoac dat PUK trung PIN moi
            assertThrows(SmartCardService.CardException.class,
                    () -> pos.completeFirstLoginChange("123456", "123456", "888888", "975310"));
            assertThrows(SmartCardService.CardException.class,
                    () -> pos.completeFirstLoginChange("123456", "246810", "888888", "888888"));
            assertThrows(SmartCardService.CardException.class,
                    () -> pos.completeFirstLoginChange("123456", "246810", "888888", "246810"));

            // Nhap sai PUK mac dinh -> bao loi nhung KHONG doi som PIN (PIN van la 123456)
            assertThrows(SmartCardService.CardException.class,
                    () -> pos.completeFirstLoginChange("123456", "246810", "000000", "975310"));
            assertTrue(pos.getSummary().mustChangePin);
            assertTrue(pos.getSummary().mustChangePuk);

            // 3. Hoan tat doi ca PIN (246810) & PUK (975310) lan dau
            pos.completeFirstLoginChange("123456", "246810", "888888", "975310");
            CardModels.CardSummary sDone = pos.getSummary();
            assertFalse(sDone.mustChangePin);
            assertFalse(sDone.mustChangePuk);
            assertFalse(sDone.requiresFirstLoginChange());
            assertTrue(pos.isPinVerifiedSession());
            pos.ejectCard();

            // 4. Lan dang nhap thu 2 (sau khi khoi dong lai) -> KHONG bat doi nua, PIN/PUK cu bi tu choi
            SmartCardService pos2 = new SmartCardService();
            pos2.switchCardFile(cardPath);
            assertThrows(SmartCardService.CardException.class, () -> pos2.verifyPin("123456"));
            pos2.verifyPin("246810");
            assertFalse(pos2.getSummary().requiresFirstLoginChange());
            assertEquals("Nguyen Van Moi", pos2.readPersonalInfo().fullName);

            // Khoa the & kiem tra PUK cu 888888 that bai, PUK moi 975310 thanh cong
            pos2.lockCardEmergency();
            assertThrows(SmartCardService.CardException.class, () -> pos2.unblockPinWithPuk("888888", "135790"));
            pos2.unblockPinWithPuk("975310", "135790");
            pos2.verifyPin("135790");
            assertTrue(pos2.isPinVerifiedSession());
        } finally {
            try (var s = Files.list(tempDir)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void testRsaSignatureVerificationOnInsertAndEveryOperationAndRejectsFakeCard() throws Exception {
        // 1. Ghi nhan lich su xac thuc ky so qua listener
        List<String> auditedActions = new java.util.ArrayList<>();
        card.setSignatureAuditListener(rec -> auditedActions.add(rec.actionCode));

        // 2. Lay khoa cong khai da dang ky cua the that va xac thuc khi cam the
        String genuinePubKey = card.getCardRsaPublicKeyBase64();
        SmartCardService.SignatureVerificationRecord insertRec = card.authenticateCardOnInsert(genuinePubKey);
        assertNotNull(insertRec);
        assertTrue(card.isRsaAuthenticatedSession());
        assertTrue(card.isVerifiedWithServerKey());
        assertEquals(1, card.getVerifiedOperationCount());

        // 3. Thuc hien moi thao tac tren the -> moi thao tac deu tu dong ky so & xac minh RSA
        card.verifyPin("123456");
        card.savePersonalInfo(new CardModels.MemberInfo(
                "FC-2026-0777", "uid_rsa", "Nguyen RSA", "0912345678", "10/10/1999", "FC Bao Mat"));
        card.readPersonalInfo();

        BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setColor(new Color(0x2563EB));
        g2.fillRect(0, 0, 100, 100);
        g2.dispose();
        card.saveAvatar(SmartCardService.compressAvatar(img));
        card.readAvatar();

        card.topUp(1_000_000);
        CardModels.PayResult paySrv = card.pay(200_000, CardConstants.TX_PAY_SERVICE, "SRV-1");
        assertNotNull(paySrv.rsaSignatureBase64);
        CardModels.PayResult payBk = card.pay(300_000, CardConstants.TX_PAY_BOOKING, "BK-1");
        assertNotNull(payBk.rsaSignatureBase64);
        card.redeemReward(10);
        card.changePin("123456", "654321");
        card.changePuk("888888", "999999");

        assertTrue(auditedActions.contains("CARD_INSERT"));
        assertTrue(auditedActions.contains("SAVE_INFO"));
        assertTrue(auditedActions.contains("READ_INFO"));
        assertTrue(auditedActions.contains("SAVE_AVATAR"));
        assertTrue(auditedActions.contains("READ_AVATAR"));
        assertTrue(auditedActions.contains("TOP_UP"));
        assertTrue(auditedActions.contains("PAY_SERVICE"));
        assertTrue(auditedActions.contains("PAY_BOOKING"));
        assertTrue(auditedActions.contains("REDEEM_REWARD"));
        assertTrue(auditedActions.contains("CHANGE_PIN"));
        assertTrue(auditedActions.contains("CHANGE_PUK"));
        assertEquals(11, card.getVerifiedOperationCount());

        // 4. Tao the GIA MAO (cap khoa RSA khac) nhung doi chieu bang khoa cong khai cua the that -> BI CHAN NGAY!
        SmartCardService fakeCard = new SmartCardService();
        fakeCard.insertNewSimulatedCard();
        SmartCardService.CardException fakeEx = assertThrows(
                SmartCardService.CardException.class,
                () -> fakeCard.authenticateCardOnInsert(genuinePubKey));
        assertEquals(SmartCardService.SW_RSA_AUTH_FAILED, fakeEx.sw);
        assertFalse(fakeCard.isRsaAuthenticatedSession());
    }

    @Test
    void testMasterKeyThreeSlotWrappingForgotPinAndAdminRecovery() throws Exception {
        Path tempFile = Files.createTempFile("footballcard-mk-3slot-", ".eeprom");
        Files.deleteIfExists(tempFile);
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(tempFile);
            svc.insertNewSimulatedCard();

            // 1. Truoc khi nhap PIN -> Master Key KHONG nam trong RAM
            assertFalse(svc.isSessionMasterKeyLoaded());
            svc.verifyPin("123456");
            assertTrue(svc.isSessionMasterKeyLoaded());

            // Ghi du lieu ca nhan & anh dai dien (duoc ma hoa bang Master Key)
            CardModels.MemberInfo origInfo = new CardModels.MemberInfo(
                    "FC-2026-0888", "uid_mk", "Doan Minh Khanh", "0912345678", "12/12/1997", "FC MasterKey");
            svc.savePersonalInfo(origInfo);

            BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = img.createGraphics();
            g2.setColor(new Color(0x059669));
            g2.fillRect(0, 0, 100, 100);
            g2.dispose();
            byte[] origAvatar = SmartCardService.compressAvatar(img);
            svc.saveAvatar(origAvatar);
            svc.topUp(900_000);

            String cipherBefore = svc.readEncryptedPersonalInfoHex();
            assertFalse(cipherBefore.isEmpty());

            // Kiem tra file EEPROM luu theo dinh dang FBC4 (khong luu MK ban ro)
            byte[] rawFile = Files.readAllBytes(tempFile);
            assertEquals((byte) 'F', rawFile[0]);
            assertEquals((byte) 'B', rawFile[1]);
            assertEquals((byte) 'C', rawFile[2]);
            assertEquals((byte) '4', rawFile[3]);

            // 2. Doi PIN & PUK -> boc lai Khe 1 & Khe 2 ma KHONG can ma hoa lai du lieu
            svc.changePin("123456", "246810");
            svc.changePuk("888888", "777666");
            assertEquals(cipherBefore, svc.readEncryptedPersonalInfoHex());
            assertEquals("Doan Minh Khanh", svc.readPersonalInfo().fullName);
            assertArrayEquals(origAvatar, svc.readAvatar());

            // 3. Quen PIN -> nhap sai 3 lan khoa the (Master Key bi xoa khoi RAM)
            svc.resetPinSession();
            assertFalse(svc.isSessionMasterKeyLoaded());
            assertThrows(SmartCardService.CardException.class, () -> svc.verifyPin("000001"));
            assertThrows(SmartCardService.CardException.class, () -> svc.verifyPin("000002"));
            assertThrows(SmartCardService.CardException.class, () -> svc.verifyPin("000003"));
            assertTrue(svc.getSummary().locked);
            assertFalse(svc.isSessionMasterKeyLoaded());

            // Mo khoa bang PUK moi (Khe 2) & cap lai PIN moi 135790 -> boc lai Khe 1 bang MK goc
            svc.unblockPinWithPuk("777666", "135790");
            assertFalse(svc.getSummary().locked);
            assertFalse(svc.isSessionMasterKeyLoaded()); // phai dang nhap lai bang PIN moi

            // Dang nhap bang PIN moi 135790 -> giai ma nguyen ven 100% du lieu & anh, ciphertext khong doi!
            svc.verifyPin("135790");
            assertTrue(svc.isSessionMasterKeyLoaded());
            assertEquals(cipherBefore, svc.readEncryptedPersonalInfoHex());
            assertEquals("Doan Minh Khanh", svc.readPersonalInfo().fullName);
            assertEquals("FC MasterKey", svc.readPersonalInfo().teamName);
            assertArrayEquals(origAvatar, svc.readAvatar());
            svc.ejectCard();
            assertFalse(svc.isSessionMasterKeyLoaded());

            // 4. Quen CA PIN LAN PUK -> khoi phuc khan cap bang Khe 3 (Admin Recovery Key)
            // Sai Admin secret -> bi tu choi voi SW_KEY_UNWRAP_FAILED
            SmartCardService.CardException wrongAdminEx = assertThrows(
                    SmartCardService.CardException.class,
                    () -> SmartCardService.adminRecoverPinPukOnDisk(
                            tempFile, "WRONG-ADMIN-KEY".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                            "555666", "444333"));
            assertEquals(CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF, wrongAdminEx.sw);

            // Dung Admin Recovery Key -> mo Khe 3 lay lai MK goc, dat lai PIN 555666 & PUK 444333
            assertTrue(SmartCardService.adminRecoverPinPukOnDisk(tempFile, "555666", "444333"));

            // Nap lai the o phien moi (mo phong khoi dong lai ung dung) -> xac nhan du lieu & anh van nguyen ven 100%!
            SmartCardService svc2 = new SmartCardService();
            svc2.switchCardFile(tempFile);
            assertFalse(svc2.isSessionMasterKeyLoaded());
            assertThrows(SmartCardService.CardException.class, () -> svc2.verifyPin("135790"));
            svc2.verifyPin("555666");
            assertTrue(svc2.isSessionMasterKeyLoaded());
            assertTrue(svc2.getSummary().requiresFirstLoginChange());
            assertEquals(cipherBefore, svc2.readEncryptedPersonalInfoHex());
            assertEquals("Doan Minh Khanh", svc2.readPersonalInfo().fullName);
            assertArrayEquals(origAvatar, svc2.readAvatar());
            assertEquals(900_000, svc2.getSummary().balance);

            // Kiem tra PUK moi 444333 tu khoi phuc Slot 3 hoat dong binh thuong
            svc2.lockCardEmergency();
            assertFalse(svc2.isSessionMasterKeyLoaded());
            svc2.unblockPinWithPuk("444333", "987654");
            svc2.verifyPin("987654");
            assertEquals("Doan Minh Khanh", svc2.readPersonalInfo().fullName);
            assertArrayEquals(origAvatar, svc2.readAvatar());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    void testAdminDirectTopUpViaSlot3AndQrSessionGeneration() throws Exception {
        Path tempFile = Files.createTempFile("footballcard-admin-topup-", ".eeprom");
        Files.deleteIfExists(tempFile);
        try {
            // 1. Phat hanh the cho thanh vien voi PIN 123456 va so du ban dau 200.000 VND
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(tempFile);
            svc.insertNewSimulatedCard();
            svc.verifyPin("123456");
            CardModels.MemberInfo origInfo = new CardModels.MemberInfo(
                    "FC-2026-0999", "uid_topup", "Nguyen Van Nap", "0987654321", "01/05/1998", "FC TopUp");
            svc.savePersonalInfo(origInfo);

            BufferedImage img = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = img.createGraphics();
            g2.setColor(new Color(0x1E3A8A));
            g2.fillRect(0, 0, 80, 80);
            g2.dispose();
            byte[] origAvatar = SmartCardService.compressAvatar(img);
            svc.saveAvatar(origAvatar);
            svc.topUp(200_000);
            svc.ejectCard();

            // 2. Cach 2 — Admin nap tien truc tiep vao file EEPROM tren o cung (KHONG can PIN chu the)
            SmartCardService.AdminTopUpResult res1 = SmartCardService.adminTopUpOnDisk(tempFile, 350_000);
            assertNotNull(res1);
            assertNotNull(res1.summary);
            assertEquals(550_000, res1.summary.balance);
            assertNotNull(res1.rsaSignatureBase64);
            assertFalse(res1.rsaSignatureBase64.isEmpty());

            // Sai khoa Quan tri (Slot 3) -> bi chan voi SW_KEY_UNWRAP_FAILED
            SmartCardService.CardException wrongAdminEx = assertThrows(
                    SmartCardService.CardException.class,
                    () -> SmartCardService.adminTopUpOnDisk(
                            tempFile, "WRONG-ADMIN-SECRET".getBytes(java.nio.charset.StandardCharsets.UTF_8), 100_000));
            assertEquals(CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF, wrongAdminEx.sw);

            // 3. Mo phong khoi dong lai POS -> doc lai the: so du 550k, Ring Buffer co TX_TOP_UP, du lieu + anh nguyen ven
            SmartCardService svc2 = new SmartCardService();
            svc2.switchCardFile(tempFile);
            svc2.verifyPin("123456");
            assertEquals(550_000, svc2.getSummary().balance);
            assertEquals("Nguyen Van Nap", svc2.readPersonalInfo().fullName);
            assertArrayEquals(origAvatar, svc2.readAvatar());
            List<CardModels.CardTxRecord> history = svc2.getOnCardTxHistory();
            assertEquals(2, history.size());
            assertEquals(CardConstants.TX_TOP_UP, history.get(0).type);
            assertEquals(350_000, history.get(0).amount);

            // 4. Admin nap tiep truc tiep khi the dang cam tren dau doc POS
            SmartCardService.AdminTopUpResult res2 = svc2.adminTopUpInsertedCard(150_000);
            assertEquals(700_000, res2.summary.balance);
            assertNotNull(res2.rsaSignatureBase64);

            // The dang bi khoa -> tu choi nap tien voi SW_CARD_LOCKED
            svc2.lockCardEmergency();
            SmartCardService.CardException lockedEx = assertThrows(
                    SmartCardService.CardException.class,
                    () -> svc2.adminTopUpInsertedCard(50_000));
            assertEquals(CardConstants.SW_CARD_LOCKED & 0xFFFF, lockedEx.sw);
            svc2.ejectCard();

            // 5. Cach 1 — Kiem tra bao mat PayOS QR (chong gian lan tu xac nhan):
            // 5a. Thieu khoa PayOS -> TU CHOI tao phien QR (khong fallback sang QR tu bam xac nhan)
            com.footballcard.card.TopUpQrService.AdminPaymentConfig noKeyCfg =
                    new com.footballcard.card.TopUpQrService.AdminPaymentConfig();
            assertThrows(com.footballcard.card.TopUpQrService.TopUpQrException.class,
                    () -> com.footballcard.card.TopUpQrService.createVerifiedPayOsSession(noKeyCfg, "FC-2026-0999", 500_000));

            // 5b. So tien duoi muc toi thieu PayOS (2.000 VND) -> bi tu choi
            com.footballcard.card.TopUpQrService.AdminPaymentConfig dummyKeyCfg =
                    new com.footballcard.card.TopUpQrService.AdminPaymentConfig();
            dummyKeyCfg.payosClientId = "cid";
            dummyKeyCfg.payosApiKey = "key";
            dummyKeyCfg.payosChecksumKey = "checksum";
            assertThrows(com.footballcard.card.TopUpQrService.TopUpQrException.class,
                    () -> com.footballcard.card.TopUpQrService.createVerifiedPayOsSession(dummyKeyCfg, "FC-2026-0999", 1_000));

            // 5c. Kiem tra doi soat trang thai tu PayOS: CHI cho phep cong tien khi PAID + khop orderCode + du tien
            long orderCode = 1735400000123L;
            String pendingJson = "{\"code\":\"00\",\"desc\":\"success\",\"data\":{\"orderCode\":1735400000123,\"amount\":500000,\"amountPaid\":0,\"amountRemaining\":500000,\"status\":\"PENDING\"}}";
            assertFalse(com.footballcard.card.TopUpQrService.parsePayOsStatusResponse(pendingJson)
                    .isBankConfirmedPaid(orderCode, 500_000));

            String partialJson = "{\"code\":\"00\",\"desc\":\"success\",\"data\":{\"orderCode\":1735400000123,\"amount\":500000,\"amountPaid\":200000,\"amountRemaining\":300000,\"status\":\"PENDING\"}}";
            assertFalse(com.footballcard.card.TopUpQrService.parsePayOsStatusResponse(partialJson)
                    .isBankConfirmedPaid(orderCode, 500_000));

            String cancelledJson = "{\"code\":\"00\",\"desc\":\"success\",\"data\":{\"orderCode\":1735400000123,\"amount\":500000,\"amountPaid\":0,\"amountRemaining\":500000,\"status\":\"CANCELLED\"}}";
            assertFalse(com.footballcard.card.TopUpQrService.parsePayOsStatusResponse(cancelledJson)
                    .isBankConfirmedPaid(orderCode, 500_000));

            String underpaidJson = "{\"code\":\"00\",\"desc\":\"success\",\"data\":{\"orderCode\":1735400000123,\"amount\":500000,\"amountPaid\":100000,\"amountRemaining\":0,\"status\":\"PAID\"}}";
            assertFalse(com.footballcard.card.TopUpQrService.parsePayOsStatusResponse(underpaidJson)
                    .isBankConfirmedPaid(orderCode, 500_000));

            String paidJson = "{\"code\":\"00\",\"desc\":\"success\",\"data\":{\"orderCode\":1735400000123,\"amount\":500000,\"amountPaid\":500000,\"amountRemaining\":0,\"status\":\"PAID\",\"transactions\":[{\"reference\":\"FT2612290001\",\"amount\":500000,\"transactionDateTime\":\"2026-12-29 00:35:00\"}]}}";
            com.footballcard.card.TopUpQrService.PaymentVerificationResult verified =
                    com.footballcard.card.TopUpQrService.parsePayOsStatusResponse(paidJson);
            assertTrue(verified.isBankConfirmedPaid(orderCode, 500_000));
            assertFalse(verified.isBankConfirmedPaid(999999L, 500_000)); // sai orderCode bi chan
            assertEquals("FT2612290001", verified.transactionRef);

            String hmac = com.footballcard.card.TopUpQrService.hmacSha256Hex("secret-key", "amount=500000");
            assertEquals(64, hmac.length());
            assertEquals("MB Bank", com.footballcard.card.TopUpQrService.resolveBankNameByBin("970422", "Other"));
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    void testEnvConfigLoadsAdminPasscodeAndPayOsKeysFromEnvFile() throws Exception {
        Path tempEnv = Files.createTempFile("smartcard-test-", ".env");
        try {
            // 1. Ghi file .env mau co comment, gia tri boc ngoac kep va inline comment
            String sample = ""
                    + "# File moi truong test\n"
                    + "ADMIN_PASSCODE=\"SuperSecret@2026\"\n"
                    + "PAYOS_CLIENT_ID=client_abc_123 # inline comment\n"
                    + "PAYOS_API_KEY='api_key_xyz_789'\n"
                    + "PAYOS_CHECKSUM_KEY=checksum_999\n"
                    + "PAYOS_RETURN_URL=https://example.com/return\n"
                    + "PAYOS_CANCEL_URL=https://example.com/cancel\n"
                    + "ADMIN_BANK_ID=VCB\n"
                    + "ADMIN_BANK_NAME=\"Vietcombank\"\n"
                    + "ADMIN_BANK_ACCOUNT_NUMBER=0123456789\n"
                    + "ADMIN_BANK_ACCOUNT_NAME=\"ADMIN TEST\"\n";
            Files.writeString(tempEnv, sample, java.nio.charset.StandardCharsets.UTF_8);

            com.footballcard.config.EnvConfig.setCustomEnvPath(tempEnv);
            assertTrue(com.footballcard.config.EnvConfig.isAdminPasscodeConfigured());
            assertTrue(com.footballcard.config.EnvConfig.verifyAdminPasscode("SuperSecret@2026"));
            assertFalse(com.footballcard.config.EnvConfig.verifyAdminPasscode("admin123"));
            assertFalse(com.footballcard.config.EnvConfig.verifyAdminPasscode(""));

            // 2. TopUpQrService doc dung 3 khoa PayOS va URL tu file .env
            com.footballcard.card.TopUpQrService.AdminPaymentConfig loaded =
                    com.footballcard.card.TopUpQrService.loadConfig(null);
            assertTrue(loaded.hasPayOsCredentials());
            assertEquals("client_abc_123", loaded.payosClientId);
            assertEquals("api_key_xyz_789", loaded.payosApiKey);
            assertEquals("checksum_999", loaded.payosChecksumKey);
            assertEquals("https://example.com/return", loaded.payosReturnUrl);
            assertEquals("https://example.com/cancel", loaded.payosCancelUrl);

            // 3. Cap nhat khoa qua EnvConfig.updateKeys giu nguyen comment va cac khoa khong cham toi
            java.util.Map<String, String> updates = new java.util.LinkedHashMap<>();
            updates.put(com.footballcard.config.EnvConfig.KEY_PAYOS_API_KEY, "new_api_key_555");
            updates.put(com.footballcard.config.EnvConfig.KEY_ADMIN_PASSCODE, "NewAdmin#99");
            com.footballcard.config.EnvConfig.updateKeys(tempEnv, updates);

            assertTrue(com.footballcard.config.EnvConfig.verifyAdminPasscode("NewAdmin#99"));
            assertFalse(com.footballcard.config.EnvConfig.verifyAdminPasscode("SuperSecret@2026"));
            assertEquals("new_api_key_555", com.footballcard.config.EnvConfig.get(com.footballcard.config.EnvConfig.KEY_PAYOS_API_KEY));
            assertEquals("client_abc_123", com.footballcard.config.EnvConfig.get(com.footballcard.config.EnvConfig.KEY_PAYOS_CLIENT_ID));
            String rawContent = Files.readString(tempEnv, java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(rawContent.contains("# File moi truong test"));

            // 4. Khi ADMIN_PASSCODE rong -> isAdminPasscodeConfigured = false & verify = false
            java.util.Map<String, String> clearPass = new java.util.LinkedHashMap<>();
            clearPass.put(com.footballcard.config.EnvConfig.KEY_ADMIN_PASSCODE, "");
            com.footballcard.config.EnvConfig.updateKeys(tempEnv, clearPass);
            assertFalse(com.footballcard.config.EnvConfig.isAdminPasscodeConfigured());
            assertFalse(com.footballcard.config.EnvConfig.verifyAdminPasscode(""));
        } finally {
            com.footballcard.config.EnvConfig.setCustomEnvPath(null);
            Files.deleteIfExists(tempEnv);
        }
    }
}
