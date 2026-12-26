import Foundation

/// Shared Client API v1 account, device security, and credential-crypto repository.
public final class IgngAccountRepository: Sendable {
    private let http: IgngHttpClient

    public init(http: IgngHttpClient) {
        self.http = http
    }

    public func getMe(tokenOverride: String? = nil) async throws -> CoreUserMeDTO {
        try await http.get(
            "/users/me",
            requireAuth: true,
            tokenOverride: tokenOverride,
            suppressAuthNotify: !(tokenOverride?.isEmpty ?? true)
        )
    }

    public func updateUsername(_ username: String) async throws -> CoreUserMeDTO {
        try await http.patch("/users/me", body: CoreUpdateProfileMeRequest(username: username))
    }

    public func uploadAvatar(
        fileName: String,
        mimeType: String,
        data: Data
    ) async throws -> CoreAvatarUploadResponseDTO {
        try await http.uploadMultipart(
            "/users/me/avatar",
            fieldName: "file",
            fileName: fileName,
            mimeType: mimeType,
            data: data
        )
    }

    public func listDevices(
        page: Int = 1,
        pageSize: Int = 30
    ) async throws -> CorePaginatedResponseDTO<CoreDeviceSessionDTO> {
        try await http.get(
            "/devices",
            query: ["page": String(page), "page_size": String(pageSize)],
            requireAuth: true
        )
    }

    public func renameDevice(deviceID: String, newName: String) async throws -> CoreDeviceSessionDTO {
        try await http.patch("/devices/\(deviceID)", body: CoreRenameDeviceRequest(deviceName: newName))
    }

    public func revokeDevice(deviceID: String) async throws {
        try await http.deleteNoContent("/devices/\(deviceID)")
    }

    public func fetchCryptoChallenge() async throws -> CryptoChallenge {
        try await http.get("/auth/crypto", requireAuth: true)
    }
}
