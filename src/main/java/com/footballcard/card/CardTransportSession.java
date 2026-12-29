package com.footballcard.card;

import com.footballcard.applet.CardConstants;
import com.footballcard.applet.FootballMemberApplet;
import com.licel.jcardsim.base.SimulatorRuntime;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import javacard.framework.Applet;

import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Cum 1 (POS Card): Ha tang giao tiep APDU & vong doi dau doc the ao jCardSim
 * (insert, reinsert, eject, switchCardFile, send APDU, kiem tra Status Word).
 */
public class CardTransportSession {

    /**
     * Subclass nho cua SimulatorRuntime de truy cap instance Applet cho viec luu/nap EEPROM ao.
     */
    private static class PersistentSimulatorRuntime extends SimulatorRuntime {
        Applet resolveApplet(AID aid) {
            return getApplet(aid);
        }
    }

    private PersistentSimulatorRuntime simulatorRuntime;
    private CardSimulator simulator;
    private AID appletAID;
    private boolean cardInserted;
    private boolean pinVerifiedSession;
    private Path storagePath;
    private Consumer<String> apduLogger;
    private Runnable onSessionReset;

    public CardTransportSession() {
        this.cardInserted = false;
        this.pinVerifiedSession = false;
    }

    void setOnSessionReset(Runnable onSessionReset) {
        this.onSessionReset = onSessionReset;
    }

    private void notifySessionReset() {
        if (onSessionReset != null) {
            onSessionReset.run();
        }
    }

    public void setStoragePath(Path storagePath) {
        this.storagePath = storagePath;
    }

    public Path getStoragePath() {
        return storagePath;
    }

    public boolean hasSavedCardOnDisk() {
        return storagePath != null && Files.isRegularFile(storagePath);
    }

    public void setApduLogger(Consumer<String> logger) {
        this.apduLogger = logger;
    }

    public boolean hasCreatedCard() {
        return simulator != null && appletAID != null;
    }

    public boolean isCardInserted() {
        return cardInserted && simulator != null;
    }

    public boolean isPinVerifiedSession() {
        return pinVerifiedSession;
    }

    void setPinVerifiedSession(boolean verified) {
        this.pinVerifiedSession = verified;
    }

    /**
     * Truy cap instance FootballMemberApplet dang chay trong jCardSim (dung cho EEPROM snapshot & Admin Slot 3).
     */
    FootballMemberApplet resolveMemberApplet() {
        if (simulatorRuntime == null || appletAID == null) {
            return null;
        }
        Applet app = simulatorRuntime.resolveApplet(appletAID);
        return (app instanceof FootballMemberApplet) ? (FootballMemberApplet) app : null;
    }

    /**
     * Khoi tao the ao jCardSim moi hoan toan va luu file EEPROM neu co cau hinh storagePath.
     */
    public void insertNewSimulatedCard() {
        simulatorRuntime = new PersistentSimulatorRuntime();
        simulator = new CardSimulator(simulatorRuntime);
        appletAID = AIDUtil.create(CardConstants.APPLET_AID_BYTES);
        simulator.installApplet(appletAID, FootballMemberApplet.class);
        simulator.selectApplet(appletAID);
        cardInserted = true;
        pinVerifiedSession = false;
        notifySessionReset();
        CardEepromStorage.persistEeprom(this);
        log("THẺ ẢO MỚI ĐÃ ĐƯỢC CÀI ĐẶT & CHỌN APPLET (AID: " + toHex(CardConstants.APPLET_AID_BYTES) + ")");
    }

    /**
     * Dua the ao vao dau doc: giu nguyen RAM neu da co, hoac tu dong nap lai tu file .eeprom tren o cung.
     *
     * @return true neu tao the moi, false neu nap/dua lai the hien co.
     */
    public boolean insertOrReinsertCard() {
        if (simulator != null && appletAID != null) {
            simulator.reset();
            simulator.selectApplet(appletAID);
            cardInserted = true;
            pinVerifiedSession = false;
            notifySessionReset();
            log("ĐÃ ĐƯA LẠI THẺ ẢO VÀO ĐẦU ĐỌC (GIỮ NGUYÊN DỮ LIỆU & MÃ PIN HIỆN TẠI).");
            return false;
        }
        if (hasSavedCardOnDisk()) {
            try {
                byte[] snapshot = Files.readAllBytes(storagePath);
                simulatorRuntime = new PersistentSimulatorRuntime();
                simulator = new CardSimulator(simulatorRuntime);
                appletAID = AIDUtil.create(CardConstants.APPLET_AID_BYTES);
                simulator.installApplet(appletAID, FootballMemberApplet.class);
                FootballMemberApplet app = resolveMemberApplet();
                if (app != null) {
                    app.importEepromSnapshot(snapshot);
                }
                simulator.selectApplet(appletAID);
                cardInserted = true;
                pinVerifiedSession = false;
                notifySessionReset();
                log("ĐÃ NẠP THẺ ẢO TỪ FILE EEPROM: " + storagePath.toAbsolutePath());
                return false;
            } catch (Exception ex) {
                log("[CẢNH BÁO] Không thể đọc file EEPROM đã lưu (" + ex.getMessage() + "), tạo thẻ mới.");
            }
        }
        insertNewSimulatedCard();
        return true;
    }

    public void ejectCard() {
        CardEepromStorage.persistEeprom(this);
        cardInserted = false;
        pinVerifiedSession = false;
        notifySessionReset();
        if (simulator != null) {
            simulator.reset();
        }
        log("ĐÃ RÚT THẺ KHỎI ĐẦU ĐỌC ẢO (DỮ LIỆU TRÊN THẺ VẪN ĐƯỢC LƯU GIỮ).");
    }

    public boolean switchCardFile(Path newStoragePath) {
        if (isCardInserted()) {
            ejectCard();
        }
        this.simulator = null;
        this.simulatorRuntime = null;
        this.appletAID = null;
        this.cardInserted = false;
        this.pinVerifiedSession = false;
        this.storagePath = newStoragePath;
        return insertOrReinsertCard();
    }

    // ===== TRUYEN NHAN APDU & KIEM TRA STATUS WORD =====

    void requireCard() throws SmartCardService.CardException {
        if (!isCardInserted()) {
            throw new SmartCardService.CardException("Chưa đưa thẻ ảo vào đầu đọc! Hãy bấm 'Khởi tạo / Quẹt thẻ ảo'.", 0x6F00);
        }
    }

    ResponseAPDU send(byte ins, int p1, int p2, byte[] data) {
        CommandAPDU cmd = (data == null || data.length == 0)
                ? new CommandAPDU(CardConstants.CLA_PROPRIETARY & 0xFF, ins & 0xFF, p1, p2)
                : new CommandAPDU(CardConstants.CLA_PROPRIETARY & 0xFF, ins & 0xFF, p1, p2, data);
        log(">> CMD : " + toHex(cmd.getBytes()));
        ResponseAPDU resp = simulator.transmitCommand(cmd);
        log("<< RESP: " + toHex(resp.getBytes()) + " [SW=" + hexSW(resp.getSW()) + "]");
        if (isMutatingInstruction(ins) || (ins == CardConstants.INS_SET_AVATAR_CHUNK && p2 == 0x01)) {
            CardEepromStorage.persistEeprom(this);
        }
        return resp;
    }

    private static boolean isMutatingInstruction(byte ins) {
        return ins == CardConstants.INS_VERIFY_PIN
                || ins == CardConstants.INS_CHANGE_PIN
                || ins == CardConstants.INS_UNBLOCK_PIN
                || ins == CardConstants.INS_LOCK_CARD
                || ins == CardConstants.INS_CHANGE_PUK
                || ins == CardConstants.INS_SET_CARD_ID
                || ins == CardConstants.INS_SET_PERSONAL_INFO
                || ins == CardConstants.INS_TOP_UP
                || ins == CardConstants.INS_PAY
                || ins == CardConstants.INS_REDEEM_REWARD;
    }

    void checkSW(ResponseAPDU resp, String errorPrefix) throws SmartCardService.CardException {
        int sw = resp.getSW();
        if (sw == 0x9000) {
            return;
        }
        if (sw == (CardConstants.SW_PIN_VERIFICATION_REQUIRED & 0xFFFF)) {
            throw new SmartCardService.CardException("Vui lòng xác thực mã PIN trước khi thực hiện thao tác này!", sw);
        }
        if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
            throw new SmartCardService.CardException("Thẻ đang bị KHÓA! Vui lòng mở khóa bằng mã PUK.", sw);
        }
        if (sw == (CardConstants.SW_INSUFFICIENT_BALANCE & 0xFFFF)) {
            throw new SmartCardService.CardException("Số dư trong thẻ không đủ để thanh toán!", sw);
        }
        if (sw == (CardConstants.SW_INSUFFICIENT_POINTS & 0xFFFF)) {
            throw new SmartCardService.CardException("Điểm tích lũy không đủ để đổi quà này!", sw);
        }
        if (sw == (CardConstants.SW_INVALID_AMOUNT & 0xFFFF)) {
            throw new SmartCardService.CardException("Số tiền / số điểm không hợp lệ!", sw);
        }
        if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
            throw new SmartCardService.CardException("Giải mã khóa chủ (Master Key) từ khe khóa thất bại! Dữ liệu khóa không hợp lệ.", sw);
        }
        throw new SmartCardService.CardException(errorPrefix + " (SW=" + hexSW(sw) + ")", sw);
    }

    void log(String msg) {
        if (apduLogger != null) {
            apduLogger.accept(msg);
        }
    }

    static byte[] packAmountAndNow(int amount) {
        int nowSec = (int) (System.currentTimeMillis() / 1000L);
        return ByteBuffer.allocate(8).putInt(amount).putInt(nowSec).array();
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "(rong)";
        }
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (byte b : bytes) {
            sb.append(String.format("%02X ", b));
        }
        return sb.toString().trim();
    }

    static String hexSW(int sw) {
        return String.format("%04X", sw & 0xFFFF);
    }
}
