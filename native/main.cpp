#include "main.h"

#include <algorithm>
#include <cstdint>
#include <fstream>
#include <iostream>
#include <limits>
#include <mutex>
#include <string>
#include <vector>

#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Media.Control.h>
#include <winrt/Windows.Storage.h>
#include <winrt/Windows.Storage.Streams.h>

using namespace winrt;
using namespace Windows::Media::Control;
using namespace Windows::Storage::Streams;

namespace {
constexpr uint64_t MAX_ARTWORK_BYTES = 10 * 1024 * 1024;
constexpr int32_t RPC_E_CHANGED_MODE_HRESULT = static_cast<int32_t>(0x80010106);

std::mutex g_smtcMutex;

void ensureWinRtInitialized() {
    thread_local bool initialized = false;
    if (initialized) {
        return;
    }

    try {
        init_apartment(apartment_type::multi_threaded);
    } catch (hresult_error const& error) {
        if (error.code() != hresult(RPC_E_CHANGED_MODE_HRESULT)) {
            throw;
        }
    }

    initialized = true;
}

jclass findClass(JNIEnv* env, char const* name) {
    jclass clazz = env->FindClass(name);
    return env->ExceptionCheck() ? nullptr : clazz;
}

jmethodID getMethod(JNIEnv* env, jclass clazz, char const* name, char const* signature) {
    if (clazz == nullptr) {
        return nullptr;
    }

    jmethodID method = env->GetMethodID(clazz, name, signature);
    return env->ExceptionCheck() ? nullptr : method;
}

jfieldID getField(JNIEnv* env, jobject obj, char const* name, char const* signature) {
    if (obj == nullptr) {
        return nullptr;
    }

    jclass clazz = env->GetObjectClass(obj);
    if (clazz == nullptr || env->ExceptionCheck()) {
        return nullptr;
    }

    jfieldID field = env->GetFieldID(clazz, name, signature);
    env->DeleteLocalRef(clazz);
    return env->ExceptionCheck() ? nullptr : field;
}

jobject createEmptyList(JNIEnv* env) {
    jclass listClass = findClass(env, "java/util/LinkedList");
    jmethodID listConstructor = getMethod(env, listClass, "<init>", "()V");
    if (listClass == nullptr || listConstructor == nullptr) {
        return nullptr;
    }

    jobject list = env->NewObject(listClass, listConstructor);
    env->DeleteLocalRef(listClass);
    return env->ExceptionCheck() ? nullptr : list;
}

jbyteArray readArtwork(JNIEnv* env, IRandomAccessStreamReference const& thumbnail) {
    if (!thumbnail) {
        return env->NewByteArray(0);
    }

    try {
        auto thumbnailStream = thumbnail.OpenReadAsync().get();
        uint64_t size = thumbnailStream.Size();
        if (size == 0 || size > MAX_ARTWORK_BYTES || size > std::numeric_limits<jsize>::max()) {
            thumbnailStream.Close();
            return env->NewByteArray(0);
        }

        auto reader = DataReader(thumbnailStream.GetInputStreamAt(0));
        reader.LoadAsync(static_cast<uint32_t>(size)).get();

        std::vector<uint8_t> buffer(static_cast<size_t>(size));
        reader.ReadBytes(array_view<uint8_t>(buffer));
        reader.Close();
        thumbnailStream.Close();

        jbyteArray artwork = env->NewByteArray(static_cast<jsize>(buffer.size()));
        if (artwork == nullptr || env->ExceptionCheck()) {
            return nullptr;
        }

        env->SetByteArrayRegion(
            artwork,
            0,
            static_cast<jsize>(buffer.size()),
            reinterpret_cast<jbyte const*>(buffer.data())
        );

        return env->ExceptionCheck() ? nullptr : artwork;
    } catch (...) {
        return env->NewByteArray(0);
    }
}

jstring newJavaString(JNIEnv* env, hstring const& value) {
    std::string text = to_string(value);
    return env->NewStringUTF(text.c_str());
}

jobject getSessionListLocked(JNIEnv* env) {
    jclass listClass = findClass(env, "java/util/LinkedList");
    jmethodID listConstructor = getMethod(env, listClass, "<init>", "()V");
    jmethodID listAdd = getMethod(env, listClass, "add", "(Ljava/lang/Object;)Z");

    jclass mediaSessionClass = findClass(env, "ru/oblamovvv/mediaplayerinfo/impl/win/WindowsMediaSession");
    jmethodID mediaSessionConstructor = getMethod(
        env,
        mediaSessionClass,
        "<init>",
        "(Lru/oblamovvv/mediaplayerinfo/MediaInfo;Ljava/lang/String;Ljava/lang/String;)V"
    );

    jclass mediaInfoClass = findClass(env, "ru/oblamovvv/mediaplayerinfo/MediaInfo");
    jmethodID mediaInfoConstructor = getMethod(
        env,
        mediaInfoClass,
        "<init>",
        "(Ljava/lang/String;Ljava/lang/String;[BJJZ)V"
    );

    if (listClass == nullptr || listConstructor == nullptr || listAdd == nullptr ||
        mediaSessionClass == nullptr || mediaSessionConstructor == nullptr ||
        mediaInfoClass == nullptr || mediaInfoConstructor == nullptr) {
        return nullptr;
    }

    jobject list = env->NewObject(listClass, listConstructor);
    if (list == nullptr || env->ExceptionCheck()) {
        return nullptr;
    }

    auto smtc = GlobalSystemMediaTransportControlsSessionManager::RequestAsync().get();
    auto sessions = smtc.GetSessions();
    for (uint32_t i = 0; i < sessions.Size(); ++i) {
        try {
            auto session = sessions.GetAt(i);
            auto timeline = session.GetTimelineProperties();
            auto mediaProperties = session.TryGetMediaPropertiesAsync().get();

            jbyteArray jArtwork = readArtwork(env, mediaProperties.Thumbnail());
            jstring jTitle = newJavaString(env, mediaProperties.Title());
            jstring jArtist = newJavaString(env, mediaProperties.Artist());
            jstring jOwner = newJavaString(env, session.SourceAppUserModelId());
            jstring jSessionId = newJavaString(env, session.SourceAppUserModelId());

            if (jArtwork == nullptr || jTitle == nullptr || jArtist == nullptr || jOwner == nullptr ||
                jSessionId == nullptr || env->ExceptionCheck()) {
                return nullptr;
            }

            jboolean jPlaying =
                session.GetPlaybackInfo().PlaybackStatus() ==
                GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing;

            auto position = timeline.Position();
            if (jPlaying) {
                position = winrt::clock::now() - timeline.LastUpdatedTime() + timeline.Position();
            }

            jlong jPosition = std::max<int64_t>(0, std::chrono::duration_cast<std::chrono::seconds>(position).count());
            jlong jDuration = std::max<int64_t>(
                0,
                std::chrono::duration_cast<std::chrono::seconds>(timeline.EndTime() - timeline.StartTime()).count()
            );

            jobject mediaInfo = env->NewObject(
                mediaInfoClass,
                mediaInfoConstructor,
                jTitle,
                jArtist,
                jArtwork,
                jPosition,
                jDuration,
                jPlaying
            );
            if (mediaInfo == nullptr || env->ExceptionCheck()) {
                return nullptr;
            }

            jobject mediaSession = env->NewObject(
                mediaSessionClass,
                mediaSessionConstructor,
                mediaInfo,
                jOwner,
                jSessionId
            );
            if (mediaSession == nullptr || env->ExceptionCheck()) {
                return nullptr;
            }

            env->CallBooleanMethod(list, listAdd, mediaSession);
            if (env->ExceptionCheck()) {
                return nullptr;
            }

            env->DeleteLocalRef(jArtwork);
            env->DeleteLocalRef(jTitle);
            env->DeleteLocalRef(jArtist);
            env->DeleteLocalRef(jOwner);
            env->DeleteLocalRef(jSessionId);
            env->DeleteLocalRef(mediaInfo);
            env->DeleteLocalRef(mediaSession);
        } catch (...) {
            env->ExceptionClear();
        }
    }

    env->DeleteLocalRef(listClass);
    env->DeleteLocalRef(mediaSessionClass);
    env->DeleteLocalRef(mediaInfoClass);
    return list;
}

template<typename Action>
void runSessionAction(JNIEnv* env, jobject obj, Action action) {
    try {
        ensureWinRtInitialized();

        jfieldID sessionIdField = getField(env, obj, "sessionId", "Ljava/lang/String;");
        if (sessionIdField == nullptr || env->ExceptionCheck()) {
            env->ExceptionClear();
            return;
        }

        auto jSessionId = static_cast<jstring>(env->GetObjectField(obj, sessionIdField));
        if (jSessionId == nullptr || env->ExceptionCheck()) {
            env->ExceptionClear();
            return;
        }

        char const* sessionIdChars = env->GetStringUTFChars(jSessionId, nullptr);
        if (sessionIdChars == nullptr || env->ExceptionCheck()) {
            env->ExceptionClear();
            env->DeleteLocalRef(jSessionId);
            return;
        }

        std::string sessionId(sessionIdChars);
        env->ReleaseStringUTFChars(jSessionId, sessionIdChars);
        env->DeleteLocalRef(jSessionId);

        std::lock_guard<std::mutex> lock(g_smtcMutex);
        auto sessions = GlobalSystemMediaTransportControlsSessionManager::RequestAsync().get().GetSessions();
        for (uint32_t i = 0; i < sessions.Size(); ++i) {
            auto session = sessions.GetAt(i);
            if (to_string(session.SourceAppUserModelId()) == sessionId) {
                action(session).get();
                return;
            }
        }
    } catch (...) {
        env->ExceptionClear();
    }
}
}

jobject Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaPlayerInfo_getMediaSessions(JNIEnv* env, jobject obj) {
    (void)obj;

    try {
        ensureWinRtInitialized();
        std::lock_guard<std::mutex> lock(g_smtcMutex);
        jobject list = getSessionListLocked(env);
        if (list != nullptr && !env->ExceptionCheck()) {
            return list;
        }
    } catch (...) {
    }

    env->ExceptionClear();
    return createEmptyList(env);
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_play(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TryPlayAsync(); });
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_pause(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TryPauseAsync(); });
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_playPause(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TryTogglePlayPauseAsync(); });
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_stop(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TryStopAsync(); });
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_next(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TrySkipNextAsync(); });
}

void Java_dev_redstones_mediaplayerinfo_impl_win_WindowsMediaSession_previous(JNIEnv* env, jobject obj) {
    runSessionAction(env, obj, [](auto const& session) { return session.TrySkipPreviousAsync(); });
}

int main() {
    init_apartment(apartment_type::multi_threaded);
    GlobalSystemMediaTransportControlsSessionManager smtc =
        GlobalSystemMediaTransportControlsSessionManager::RequestAsync().get();
    auto sessions = smtc.GetSessions();
    for (uint32_t i = 0; i < sessions.Size(); ++i) {
        auto session = sessions.GetAt(i);
        auto mediaProps = session.TryGetMediaPropertiesAsync().get();
        auto title = to_string(mediaProps.Title());
        auto artist = to_string(mediaProps.Artist());
        auto thumbnail = mediaProps.Thumbnail().OpenReadAsync().get();
        auto reader = DataReader(thumbnail.GetInputStreamAt(0));
        reader.LoadAsync(static_cast<uint32_t>(thumbnail.Size())).get();
        std::vector<uint8_t> buffer(static_cast<size_t>(thumbnail.Size()));
        reader.ReadBytes(array_view<uint8_t>(buffer));
        reader.Close();
        std::ofstream file("thumbnail.png", std::ios::out | std::ios::binary);
        file.write(reinterpret_cast<char*>(buffer.data()), static_cast<std::streamsize>(buffer.size()));
        file.close();
        auto timeline = session.GetTimelineProperties();
        long long positionFrom =
            (std::chrono::duration_cast<std::chrono::milliseconds>(timeline.LastUpdatedTime().time_since_epoch()).count() -
             11647238400000) /
            1000;
        long long now =
            (std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count()) /
            1000;
        long long pos = std::chrono::duration_cast<std::chrono::seconds>(timeline.Position()).count();
        std::cout << title << std::endl;
        std::cout << artist << std::endl;
        std::cout << positionFrom << std::endl;
        std::cout << now << std::endl;
        std::cout << pos << std::endl;
        std::cout << now - positionFrom + pos << std::endl;
        std::cout << std::chrono::duration_cast<std::chrono::seconds>(
                         winrt::clock::now() - timeline.LastUpdatedTime() + timeline.Position()
                     ).count()
                  << std::endl;
    }
    return 0;
}
