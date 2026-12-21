#define DISCORDPP_IMPLEMENTATION
#include <jni.h>
#include <android/log.h>

#if __has_include(<discord_partner_sdk/discordpp.h>)
#include <discord_partner_sdk/discordpp.h>
#else
#include <discordpp.h>
#endif

#include <chrono>
#include <cstdint>
#include <exception>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

#define LOG_TAG "DiscordRpcBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// Callback state is shared with the SDK callback, but is independent of the JNI handle.
// That keeps a late callback from dereferencing a destroyed BridgeClient.
struct CallbackState {
    std::mutex mutex;
    std::string status;
    uint64_t revision = 0;
};

struct BridgeClient {
    std::unique_ptr<discordpp::Client> client;
    std::mutex mutex;
    std::shared_ptr<CallbackState> callbacks;
};

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

BridgeClient* fromHandle(jlong handle) {
    return reinterpret_cast<BridgeClient*>(static_cast<intptr_t>(handle));
}

void publishCallbackStatus(const std::shared_ptr<CallbackState>& state, uint64_t revision,
                           bool successful, const std::string& message) {
    std::lock_guard<std::mutex> lock(state->mutex);
    if (state->revision != revision) return;
    if (successful) {
        state->status = "SUCCESS";
    } else {
        state->status = "ERROR:" + (message.empty() ? "Unknown Discord RPC error" : message);
    }
}

void publishImmediateError(const std::shared_ptr<CallbackState>& state,
                           const std::string& message) {
    std::lock_guard<std::mutex> lock(state->mutex);
    ++state->revision;
    state->status = "ERROR:" + (message.empty() ? "Unknown Discord RPC error" : message);
}

void invalidateCallbacks(const std::shared_ptr<CallbackState>& state) {
    std::lock_guard<std::mutex> lock(state->mutex);
    ++state->revision;
    state->status.clear();
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativeSdkAvailable(JNIEnv*, jclass) {
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativeCreate(
        JNIEnv* env, jclass, jstring applicationId) {
    try {
        const std::string id = fromJava(env, applicationId);
        if (id.empty() || id.find_first_not_of("0123456789") != std::string::npos) return 0;
        const uint64_t numericId = std::stoull(id);
        if (numericId == 0) return 0;

        std::unique_ptr<BridgeClient> holder(new BridgeClient());
        holder->callbacks = std::make_shared<CallbackState>();
        holder->client.reset(new discordpp::Client());
        holder->client->SetApplicationId(numericId);
        // Android RPC talks to the installed Discord app; no Connect/OAuth call is needed.
        LOGI("Discord RPC client initialized");
        return static_cast<jlong>(reinterpret_cast<intptr_t>(holder.release()));
    } catch (const std::exception& error) {
        LOGE("Discord RPC initialization failed: %s", error.what());
    } catch (...) {
        LOGE("Discord RPC initialization failed");
    }
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativeUpdatePresence(
        JNIEnv* env, jclass, jlong handle, jstring name, jstring details, jstring state,
        jlong startEpochSeconds, jstring largeImage) {
    BridgeClient* holder = fromHandle(handle);
    if (holder == nullptr) return;
    std::lock_guard<std::mutex> lock(holder->mutex);
    if (!holder->client) return;
    try {
        discordpp::Activity activity;
        activity.SetType(discordpp::ActivityTypes::Playing);
        const std::string nameText = fromJava(env, name);
        activity.SetName(nameText.empty() ? "RwLauncher" : nameText);
        const std::string detailsText = fromJava(env, details);
        const std::string stateText = fromJava(env, state);
        if (!detailsText.empty()) activity.SetDetails(detailsText);
        if (!stateText.empty()) activity.SetState(stateText);
        if (startEpochSeconds > 0) {
            discordpp::ActivityTimestamps timestamps;
            // The Social SDK API expects Unix timestamps in seconds.
            timestamps.SetStart(static_cast<uint64_t>(startEpochSeconds));
            activity.SetTimestamps(timestamps);
        }

        const std::string largeImageText = fromJava(env, largeImage);
        if (!largeImageText.empty()) {
            // Discord requires an uploaded asset key or a publicly accessible HTTPS URL.
            discordpp::ActivityAssets assets;
            assets.SetLargeImage(largeImageText);
            assets.SetLargeText(nameText.empty() ? "RwLauncher" : nameText);
            activity.SetAssets(assets);
        }

        uint64_t revision;
        {
            std::lock_guard<std::mutex> callbackLock(holder->callbacks->mutex);
            revision = ++holder->callbacks->revision;
            holder->callbacks->status.clear();
        }
        std::shared_ptr<CallbackState> callbacks = holder->callbacks;
        holder->client->UpdateRichPresence(activity, [callbacks, revision](discordpp::ClientResult result) {
            publishCallbackStatus(callbacks, revision, result.Successful(), result.ToString());
        });
    } catch (const std::exception& error) {
        LOGE("Discord Rich Presence update failed: %s", error.what());
        publishImmediateError(holder->callbacks, error.what());
    } catch (...) {
        LOGE("Discord Rich Presence update failed");
        publishImmediateError(holder->callbacks, "Unknown native error");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativeClearPresence(
        JNIEnv*, jclass, jlong handle) {
    BridgeClient* holder = fromHandle(handle);
    if (holder == nullptr) return;
    std::lock_guard<std::mutex> lock(holder->mutex);
    if (!holder->client) return;
    invalidateCallbacks(holder->callbacks);
    try {
        holder->client->ClearRichPresence();
    } catch (const std::exception& error) {
        LOGE("Discord Rich Presence clear failed: %s", error.what());
    } catch (...) {
        LOGE("Discord Rich Presence clear failed");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativePump(
        JNIEnv* env, jclass, jlong handle) {
    BridgeClient* holder = fromHandle(handle);
    if (holder == nullptr) return nullptr;
    try {
        discordpp::RunCallbacks();
    } catch (const std::exception& error) {
        return env->NewStringUTF((std::string("ERROR:") + error.what()).c_str());
    } catch (...) {
        return env->NewStringUTF("ERROR:Discord callback pump failed");
    }

    std::lock_guard<std::mutex> lock(holder->callbacks->mutex);
    if (holder->callbacks->status.empty()) return nullptr;
    const std::string status = holder->callbacks->status;
    holder->callbacks->status.clear();
    return env->NewStringUTF(status.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_discord_DiscordRpcClient_nativeDestroy(
        JNIEnv*, jclass, jlong handle, jboolean clearPresence) {
    BridgeClient* holder = fromHandle(handle);
    if (holder == nullptr) return;
    {
        std::lock_guard<std::mutex> lock(holder->mutex);
        if (holder->client) {
            invalidateCallbacks(holder->callbacks);
            try {
                if (clearPresence == JNI_TRUE) {
                    holder->client->ClearRichPresence();
                    // ClearRichPresence has no result callback. Drain briefly before teardown,
                    // without claiming that Discord confirmed the clear.
                    for (int i = 0; i < 5; ++i) {
                        discordpp::RunCallbacks();
                        std::this_thread::sleep_for(std::chrono::milliseconds(50));
                    }
                }
            } catch (...) {
                LOGE("Discord RPC shutdown failed");
            }
            holder->client.reset();
        }
    }
    delete holder;
}
