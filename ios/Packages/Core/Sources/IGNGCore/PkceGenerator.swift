import CryptoKit
import Foundation
import Security

public struct PkcePair: Equatable, Sendable {
    public let verifier: String
    public let challenge: String
    public let state: String

    public init(verifier: String, challenge: String, state: String) {
        self.verifier = verifier
        self.challenge = challenge
        self.state = state
    }
}

/// RFC 7636 PKCE S256 generator backed by `CryptoKit` and `SecRandomCopyBytes`.
public enum PkceGenerator {
    public static func generate() -> PkcePair {
        let verifier = generateCodeVerifier()
        return PkcePair(
            verifier: verifier,
            challenge: generateCodeChallenge(verifier),
            state: generateState()
        )
    }

    public static func generateCodeVerifier(byteLength: Int = 48) -> String {
        let clamped = max(32, min(96, byteLength))
        return base64URLEncode(randomBytes(count: clamped))
    }

    public static func generateCodeChallenge(_ verifier: String) -> String {
        let data = Data(verifier.utf8)
        let digest = SHA256.hash(data: data)
        return base64URLEncode(Data(digest))
    }

    public static func generateState(byteLength: Int = 24) -> String {
        let clamped = max(16, min(48, byteLength))
        return base64URLEncode(randomBytes(count: clamped))
    }

    public static func base64URLEncode(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static func randomBytes(count: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: count)
        let status = SecRandomCopyBytes(kSecRandomDefault, count, &bytes)
        if status == errSecSuccess {
            return Data(bytes)
        }
        var generator = SystemRandomNumberGenerator()
        for index in 0..<count {
            bytes[index] = UInt8.random(in: 0...255, using: &generator)
        }
        return Data(bytes)
    }
}
