package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.RSAPrivateKey;
import javacard.security.RSAPublicKey;
import javacard.security.Signature;

/**
 * Cum 5 (Applet): Sinh cap khoa RSA-1024 ngay tren chip, xuat Public Key (Modulus/Exponent)
 * va ky so challenge (SHA1withRSA) chong gia mao the. Private Key khong bao gio roi khoi chip.
 */
final class RsaSignatureModule {

    private final KeyPair rsaKeyPair;
    final RSAPublicKey rsaPublicKey;
    final RSAPrivateKey rsaPrivateKey;
    private final Signature rsaSignature;
    private final PinAuthManager auth;

    RsaSignatureModule(PinAuthManager auth) {
        this.auth = auth;
        rsaKeyPair = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        rsaKeyPair.genKeyPair();
        rsaPublicKey = (RSAPublicKey) rsaKeyPair.getPublic();
        rsaPrivateKey = (RSAPrivateKey) rsaKeyPair.getPrivate();
        rsaSignature = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
    }

    void getPublicKey(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        byte p1 = buf[ISO7816.OFFSET_P1];
        short len;
        if (p1 == 0x00) {
            len = rsaPublicKey.getModulus(buf, (short) 0);
        } else if (p1 == 0x01) {
            len = rsaPublicKey.getExponent(buf, (short) 0);
        } else {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
            return;
        }
        apdu.setOutgoingAndSend((short) 0, len);
    }

    void signChallenge(APDU apdu) {
        auth.checkNotLocked();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > 128) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] challenge = new byte[len];
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, challenge, (short) 0, len);

        rsaSignature.init(rsaPrivateKey, Signature.MODE_SIGN);
        short sigLen = rsaSignature.sign(challenge, (short) 0, len, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, sigLen);
    }
}
