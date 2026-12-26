import CryptoKit
import Foundation
import Security

/// Native Swift implementation of `@igng/credential-envelope/client.js` (`RSA-OAEP-256 + A256GCM`),
/// matching Android `CredentialEnvelopeSeal.kt`.
public enum CredentialEnvelopeSeal {
    public enum SealError: Error, LocalizedError, Sendable {
        case invalidChallenge
        case invalidPublicKey
        case encryptionFailed

        public var errorDescription: String? {
            switch self {
            case .invalidChallenge: "加密挑战参数无效，请重试。"
            case .invalidPublicKey: "服务端公钥无效，请重试。"
            case .encryptionFailed: "敏感信息加密失败，请重试。"
            }
        }
    }

    public static func seal(
        challenge: CryptoChallenge,
        fields: [String: String],
        fallbackNowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) throws -> SealedCredential {
        let spkiBase64 = challenge.resolvedPublicKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !challenge.nonce.isEmpty, !spkiBase64.isEmpty else {
            throw SealError.invalidChallenge
        }
        guard let spkiData = Data(base64Encoded: spkiBase64) else {
            throw SealError.invalidPublicKey
        }
        let pkcs1Data = Self.extractRSAPublicKeyFromSPKI(spkiData) ?? spkiData
        let keyAttrs: [CFString: Any] = [
            kSecAttrKeyType: kSecAttrKeyTypeRSA,
            kSecAttrKeyClass: kSecAttrKeyClassPublic,
        ]
        var keyError: Unmanaged<CFError>?
        guard let rsaPublicKey = SecKeyCreateWithData(pkcs1Data as CFData, keyAttrs as CFDictionary, &keyError) else {
            throw SealError.invalidPublicKey
        }

        let ts = challenge.resolvedServerTimeMs ?? fallbackNowMs
        let payloadData = try JSONSerialization.data(withJSONObject: fields, options: [])

        let aesKey = SymmetricKey(size: .bits256)
        var ivBytes = [UInt8](repeating: 0, count: 12)
        guard SecRandomCopyBytes(kSecRandomDefault, ivBytes.count, &ivBytes) == errSecSuccess else {
            throw SealError.encryptionFailed
        }
        let nonce = try AES.GCM.Nonce(data: ivBytes)
        let aad = Data("\(challenge.nonce)|\(ts)".utf8)
        let sealed = try AES.GCM.seal(payloadData, using: aesKey, nonce: nonce, authenticating: aad)
        let combinedCiphertext = sealed.ciphertext + sealed.tag

        let aesKeyData = aesKey.withUnsafeBytes { Data($0) }
        var encError: Unmanaged<CFError>?
        guard let wrappedKey = SecKeyCreateEncryptedData(
            rsaPublicKey,
            .rsaEncryptionOAEPSHA256,
            aesKeyData as CFData,
            &encError
        ) as Data? else {
            throw SealError.encryptionFailed
        }

        return SealedCredential(
            nonce: challenge.nonce,
            ts: ts,
            ek: wrappedKey.base64EncodedString(),
            iv: Data(ivBytes).base64EncodedString(),
            ct: combinedCiphertext.base64EncodedString()
        )
    }

    /// Strips the ASN.1 SubjectPublicKeyInfo wrapper (if present) so `SecKeyCreateWithData`
    /// accepts standard X.509 SPKI RSA public keys returned by Node/Web Crypto backends.
    private static func extractRSAPublicKeyFromSPKI(_ spki: Data) -> Data? {
        let bytes = [UInt8](spki)
        // Standard RSA OID: 1.2.840.113549.1.1.1
        let rsaOID: [UInt8] = [0x06, 0x09, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x01]
        guard let oidRange = bytes.firstRange(of: rsaOID) else { return nil }
        var index = oidRange.upperBound
        // Skip optional NULL (0x05, 0x00)
        if index + 1 < bytes.count, bytes[index] == 0x05, bytes[index + 1] == 0x00 {
            index += 2
        }
        // Expect BIT STRING (0x03)
        guard index < bytes.count, bytes[index] == 0x03 else { return nil }
        index += 1
        guard let (bitLength, nextIndex) = readASN1Length(bytes, from: index), bitLength > 1 else {
            return nil
        }
        index = nextIndex
        // Skip unused-bits byte (0x00)
        guard index < bytes.count, bytes[index] == 0x00 else { return nil }
        index += 1
        let end = index + bitLength - 1
        guard end <= bytes.count else { return nil }
        return Data(bytes[index..<end])
    }

    private static func readASN1Length(_ bytes: [UInt8], from start: Int) -> (Int, Int)? {
        guard start < bytes.count else { return nil }
        let first = bytes[start]
        if first < 0x80 {
            return (Int(first), start + 1)
        }
        let count = Int(first & 0x7F)
        guard count > 0, count <= 4, start + 1 + count <= bytes.count else { return nil }
        var length = 0
        for offset in 0..<count {
            length = (length << 8) | Int(bytes[start + 1 + offset])
        }
        return (length, start + 1 + count)
    }
}
