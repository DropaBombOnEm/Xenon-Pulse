// Discord Social SDK bridge for Xenon Pulse.
//
// Written against discordpp.h for this project (not derived from another app's bridge).
// One worker thread owns the discordpp::Client. Kotlin hands us "latest state wins"
// commands; the worker paces them (Discord rate-limits rich presence updates) and keeps
// calling discordpp::RunCallbacks() so results and disconnects are observed.

#include <jni.h>

#include <android/log.h>

#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>

#define XP_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DiscordJni", __VA_ARGS__)

namespace {

using SteadyClock = std::chrono::steady_clock;

JavaVM* g_vm = nullptr;
jclass g_bridge_class = nullptr;
jmethodID g_on_status = nullptr;

constexpr jlong kNormalIntervalMs = 5000;  // Discord throttles faster than this
constexpr jlong kUrgentIntervalMs = 1000;  // clears / explicit urgent updates

struct Presence {
    int type = 0;  // ActivityTypes: Playing = 0
    std::string name;
    std::string details;
    std::string state;
    std::string large_image;
    std::string large_text;
    std::string small_image;
    std::string small_text;
    std::vector<std::pair<std::string, std::string>> buttons;
    uint64_t start_ms = 0;
    uint64_t end_ms = 0;
    bool clear = false;
    bool urgent = false;
};

std::mutex g_mutex;
std::condition_variable g_cv;
std::unique_ptr<Presence> g_pending;  // newest wins: replaced, never queued
uint64_t g_app_id = 0;
bool g_stop_requested = false;
bool g_worker_running = false;
std::thread g_worker;
SteadyClock::time_point g_last_sent = SteadyClock::now();
bool g_has_sent = false;

void NotifyStatus(bool ok, const std::string& message) {
    if (g_vm == nullptr || g_bridge_class == nullptr || g_on_status == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring text = env->NewStringUTF(message.c_str());
    env->CallStaticVoidMethod(g_bridge_class, g_on_status, ok ? JNI_TRUE : JNI_FALSE, text);
    if (text != nullptr) env->DeleteLocalRef(text);
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) g_vm->DetachCurrentThread();
}

discordpp::Activity BuildActivity(const Presence& p) {
    discordpp::Activity activity;
    activity.SetType(static_cast<discordpp::ActivityTypes>(p.type));
    if (!p.name.empty()) activity.SetName(p.name);
    if (!p.details.empty()) activity.SetDetails(p.details);
    if (!p.state.empty()) activity.SetState(p.state);
    activity.SetStatusDisplayType(discordpp::StatusDisplayTypes::Details);

    bool has_assets = false;
    discordpp::ActivityAssets assets;
    if (!p.large_image.empty()) {
        assets.SetLargeImage(p.large_image);
        has_assets = true;
    }
    if (!p.large_text.empty()) {
        assets.SetLargeText(p.large_text);
        has_assets = true;
    }
    if (!p.small_image.empty()) {
        assets.SetSmallImage(p.small_image);
        has_assets = true;
    }
    if (!p.small_text.empty()) {
        assets.SetSmallText(p.small_text);
        has_assets = true;
    }
    if (has_assets) activity.SetAssets(assets);

    if (p.start_ms > 0 || p.end_ms > 0) {
        discordpp::ActivityTimestamps timestamps;
        if (p.start_ms > 0) timestamps.SetStart(p.start_ms);
        if (p.end_ms > 0) timestamps.SetEnd(p.end_ms);
        activity.SetTimestamps(timestamps);
    }

    for (const auto& button : p.buttons) {
        discordpp::ActivityButton activity_button;
        activity_button.SetLabel(button.first);
        activity_button.SetUrl(button.second);
        activity.AddButton(activity_button);
    }

    return activity;
}

void WorkerLoop() {
    discordpp::Client client;
    client.SetApplicationId(g_app_id);
    // Without this the SDK has no IPC to the Discord client: UpdateRichPresence still reports
    // success locally, but nothing is ever sent, so no activity appears anywhere.
    client.SetStatusChangedCallback(
        [](discordpp::Client::Status status,
           discordpp::Client::Error error,
           int32_t error_detail) {
            XP_LOGI(
                "status changed: %d error %d detail %d",
                static_cast<int>(status),
                static_cast<int>(error),
                error_detail);
        });
    client.Connect();
    XP_LOGI("client connecting for app %llu", static_cast<unsigned long long>(g_app_id));
    int last_status = -1;
    auto last_connect_attempt = SteadyClock::now();

    auto last_callbacks = SteadyClock::now();

    while (true) {
        Presence command;
        bool has_command = false;

        const int status = static_cast<int>(client.GetStatus());
        if (status != last_status) {
            XP_LOGI("client status %d", status);
            last_status = status;
        }
        // The client can refuse or drop the IPC (Discord not running yet, third-party client
        // restarting); retry on a slow loop instead of sitting disconnected forever.
        if (status == 0) {
            const auto now = SteadyClock::now();
            const auto since = std::chrono::duration_cast<std::chrono::milliseconds>(
                                   now - last_connect_attempt)
                                   .count();
            if (since >= 8000) {
                last_connect_attempt = now;
                XP_LOGI("reconnecting");
                client.Connect();
            }
        }

        {
            std::unique_lock<std::mutex> lock(g_mutex);
            g_cv.wait_for(lock, std::chrono::milliseconds(250), [] {
                return g_stop_requested || g_pending != nullptr;
            });
            if (g_stop_requested) break;

            // Only send once the IPC is up (Status::Connected or better); the newest state stays
            // queued until then instead of being dropped.
            if (g_pending && status >= 2) {
                const auto now = SteadyClock::now();
                const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
                                         now - g_last_sent)
                                         .count();
                const bool urgent = g_pending->clear || g_pending->urgent;
                const jlong floor_ms = urgent ? kUrgentIntervalMs : kNormalIntervalMs;
                if (!g_has_sent || elapsed >= floor_ms) {
                    command = std::move(*g_pending);
                    g_pending.reset();
                    g_last_sent = now;
                    g_has_sent = true;
                    has_command = true;
                }
            }
        }

        if (has_command) {
            if (command.clear) {
                client.ClearRichPresence();
                NotifyStatus(true, "cleared");
            } else {
                auto activity = BuildActivity(command);
                client.UpdateRichPresence(activity, [](discordpp::ClientResult result) {
                    if (result.Successful()) {
                        NotifyStatus(true, "ok");
                    } else {
                        NotifyStatus(false, result.Error());
                    }
                });
            }
        }

        const auto now = SteadyClock::now();
        if (std::chrono::duration_cast<std::chrono::milliseconds>(now - last_callbacks).count() >=
            900) {
            discordpp::RunCallbacks();
            last_callbacks = now;
        }
    }

    client.ClearRichPresence();
    discordpp::RunCallbacks();
    client.Disconnect();
    XP_LOGI("client disconnected");
}

/** Stops the worker if it is running. Must be called without holding g_mutex. */
void StopWorker() {
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_worker_running) {
            g_pending.reset();
            return;
        }
        g_stop_requested = true;
        g_pending.reset();
    }
    g_cv.notify_all();
    if (g_worker.joinable()) g_worker.join();
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_worker_running = false;
        g_stop_requested = false;
        g_has_sent = false;
    }
}

void StartWorker(uint64_t app_id) {
    StopWorker();
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_app_id = app_id;
        g_worker_running = true;
        g_stop_requested = false;
        g_has_sent = false;
    }
    g_worker = std::thread(WorkerLoop);
}

void Enqueue(Presence presence) {
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_worker_running) return;
        g_pending = std::make_unique<Presence>(std::move(presence));
    }
    g_cv.notify_all();
}

std::string ToString(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

void CacheBridge(JNIEnv* env) {
    if (g_bridge_class == nullptr) {
        jclass local = env->FindClass("com/example/data/discord/DiscordNative");
        if (local != nullptr) {
            g_bridge_class = static_cast<jclass>(env->NewGlobalRef(local));
            env->DeleteLocalRef(local);
        }
    }
    if (g_on_status == nullptr && g_bridge_class != nullptr) {
        g_on_status = env->GetStaticMethodID(g_bridge_class, "onStatus", "(ZLjava/lang/String;)V");
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            g_on_status = nullptr;
        }
    }
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_data_discord_DiscordNative_nativeStart(JNIEnv* env, jclass /*clazz*/, jlong app_id) {
    CacheBridge(env);
    if (app_id <= 0) return;
    StartWorker(static_cast<uint64_t>(app_id));
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_data_discord_DiscordNative_nativeStop(JNIEnv* /*env*/, jclass /*clazz*/) {
    StopWorker();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_data_discord_DiscordNative_nativeClear(JNIEnv* /*env*/, jclass /*clazz*/) {
    Presence presence;
    presence.clear = true;
    presence.urgent = true;
    Enqueue(std::move(presence));
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_data_discord_DiscordNative_nativeSetPresence(
    JNIEnv* env,
    jclass /*clazz*/,
    jint type,
    jstring name,
    jstring details,
    jstring state,
    jlong start_ms,
    jlong end_ms,
    jstring large_image,
    jstring large_text,
    jstring small_image,
    jstring small_text,
    jobjectArray button_labels,
    jobjectArray button_urls,
    jboolean urgent) {
    Presence presence;
    presence.type = static_cast<int>(type);
    presence.name = ToString(env, name);
    presence.details = ToString(env, details);
    presence.state = ToString(env, state);
    presence.start_ms = start_ms > 0 ? static_cast<uint64_t>(start_ms) : 0;
    presence.end_ms = end_ms > 0 ? static_cast<uint64_t>(end_ms) : 0;
    presence.large_image = ToString(env, large_image);
    presence.large_text = ToString(env, large_text);
    presence.small_image = ToString(env, small_image);
    presence.small_text = ToString(env, small_text);
    presence.urgent = urgent == JNI_TRUE;

    if (button_labels != nullptr && button_urls != nullptr) {
        const jsize label_count = env->GetArrayLength(button_labels);
        const jsize url_count = env->GetArrayLength(button_urls);
        const jsize count = label_count < url_count ? label_count : url_count;
        for (jsize i = 0; i < count; ++i) {
            auto label = static_cast<jstring>(env->GetObjectArrayElement(button_labels, i));
            auto url = static_cast<jstring>(env->GetObjectArrayElement(button_urls, i));
            std::string label_text = ToString(env, label);
            std::string url_text = ToString(env, url);
            if (label != nullptr) env->DeleteLocalRef(label);
            if (url != nullptr) env->DeleteLocalRef(url);
            if (!label_text.empty() && !url_text.empty()) {
                presence.buttons.emplace_back(std::move(label_text), std::move(url_text));
            }
        }
    }

    Enqueue(std::move(presence));
}

