import Foundation

enum MediaCommand: UInt32 {
    case pause = 1, togglePlayPause = 2, next = 4, previous = 5
}

/// Controls whatever app is playing, through the private MediaRemote framework that Control
/// Center uses. iOS has no public API for this, which is why the app can't be on the App Store.
enum MediaControl {
    private typealias SendCommand = @convention(c) (UInt32, CFDictionary?) -> Bool

    private static let sendCommand: SendCommand? = {
        guard let handle = dlopen("/System/Library/PrivateFrameworks/MediaRemote.framework/MediaRemote", RTLD_NOW),
              let symbol = dlsym(handle, "MRMediaRemoteSendCommand") else { return nil }
        return unsafeBitCast(symbol, to: SendCommand.self)
    }()

    static func send(_ command: MediaCommand) -> Bool {
        sendCommand?(command.rawValue, nil) ?? false
    }
}
