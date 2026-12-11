#include <cerrno>
#include <climits>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#ifndef MODIFY_FS_HOST_TEST
#include <jni.h>
#include <new>
#include <string>
#include <vector>
#endif

namespace {
constexpr char kPrefix[] = "/proc/self/fd/";
constexpr std::size_t kPrefixLength = sizeof(kPrefix) - 1;
constexpr std::size_t kMaximumPath = kPrefixLength + 10 + 1 + 255;
constexpr unsigned int kRenameNoReplace = 1;
constexpr std::size_t kMaximumRoot = 4096;

// Reject non-UTF-8 names too: the Java UI cannot safely round-trip their identities.
bool validUtf8(const unsigned char* bytes, std::size_t size) {
    std::size_t position = 0;
    while (position < size) {
        unsigned int code = bytes[position++];
        if (code < 0x80) continue;
        unsigned int remaining;
        unsigned int minimum;
        if (code >= 0xc2 && code <= 0xdf) { remaining = 1; minimum = 0x80; code &= 0x1f; }
        else if (code >= 0xe0 && code <= 0xef) { remaining = 2; minimum = 0x800; code &= 0x0f; }
        else if (code >= 0xf0 && code <= 0xf4) { remaining = 3; minimum = 0x10000; code &= 0x07; }
        else return false;
        if (remaining > size - position) return false;
        for (unsigned int i = 0; i < remaining; ++i) {
            unsigned int value = bytes[position++];
            if ((value & 0xc0) != 0x80) return false;
            code = (code << 6) | (value & 0x3f);
        }
        if (code < minimum || code > 0x10ffff || (code >= 0xd800 && code <= 0xdfff)) return false;
    }
    return true;
}

bool anchored(const char* path) {
    if (path == nullptr) return false;
    const std::size_t length = strnlen(path, kMaximumPath + 1);
    if (length > kMaximumPath || length < kPrefixLength + 3
            || std::memcmp(path, kPrefix, kPrefixLength) != 0) return false;
    std::size_t position = kPrefixLength;
    uint64_t descriptor = 0;
    unsigned int digits = 0;
    while (position < length && path[position] >= '0' && path[position] <= '9') {
        if (++digits > 10) return false;
        descriptor = descriptor * 10 + static_cast<unsigned int>(path[position++] - '0');
        if (descriptor > INT_MAX) return false;
    }
    if (digits == 0 || position >= length || path[position++] != '/') return false;
    const char* name = path + position;
    const std::size_t nameLength = length - position;
    if (nameLength == 0 || nameLength > 255
            || (nameLength == 1 && name[0] == '.')
            || (nameLength == 2 && name[0] == '.' && name[1] == '.')) return false;
    for (std::size_t i = 0; i < nameLength; ++i) {
        unsigned char value = static_cast<unsigned char>(name[i]);
        if (value < 32 || value == 127 || value == '/' || value == '\\') return false;
    }
    return validUtf8(reinterpret_cast<const unsigned char*>(name), nameLength);
}

bool cacheRoot(const char* path) {
    if (path == nullptr || path[0] != '/') return false;
    const std::size_t size = strnlen(path, kMaximumRoot + 1);
    if (size < 6 || size > kMaximumRoot || std::strcmp(path + size - 6, "/cache") != 0
            || !validUtf8(reinterpret_cast<const unsigned char*>(path), size)) return false;
    // Java obtains this root from Context.getCacheDir().getCanonicalPath().
    for (std::size_t position = 1, begin = 1; position <= size; ++position) {
        const unsigned char value = static_cast<unsigned char>(path[position]);
        if (position != size && (value < 32 || value == 127 || value == '\\')) return false;
        if (position == size || value == '/') {
            const std::size_t length = position - begin;
            if (length == 0 || (length == 1 && path[begin] == '.')
                    || (length == 2 && path[begin] == '.' && path[begin + 1] == '.')) return false;
            begin = position + 1;
        }
    }
    return true;
}
}

// Fixed purposes only: storage root, app cache root, anchored directory, read file, create file.
// New descriptors are atomically close-on-exec and are adopted without POSIX dup clearing the flag.
extern "C" int modify_open_owned(const char* path, int kind) {
    if (kind < 0 || kind > 4 || path == nullptr) return -EINVAL;
    if (kind == 0) { if (std::strcmp(path, "/storage/emulated/0") != 0) return -EINVAL; }
    else if (kind == 1) { if (!cacheRoot(path)) return -EINVAL; }
    else if (!anchored(path)) return -EINVAL;
    int flags = O_CLOEXEC | O_NONBLOCK | O_NOCTTY;
    if (kind != 0) flags |= O_NOFOLLOW;
    if (kind <= 2) flags |= O_RDONLY | O_DIRECTORY;
    else if (kind == 3) flags |= O_RDONLY;
    else flags |= O_WRONLY | O_CREAT | O_EXCL;
    int descriptor;
    do { descriptor = open(path, flags, 0600); } while (descriptor == -1 && errno == EINTR);
    if (descriptor < 0) return -errno;
    struct stat status;
    int result;
    do { result = fstat(descriptor, &status); } while (result == -1 && errno == EINTR);
    if (result == -1) { const int error = errno; close(descriptor); return -error; }
    if (kind <= 2 ? !S_ISDIR(status.st_mode) : !S_ISREG(status.st_mode)) {
        close(descriptor); return kind <= 2 ? -ENOTDIR : -EINVAL;
    }
    return descriptor;
}

// The same function is exercised on Linux by the host regression check.
// Negative errno is returned so no error-path fallback can accidentally clobber a target.
extern "C" int modify_rename_noreplace(const char* source, const char* destination) {
    if (!anchored(source) || !anchored(destination)) return -EINVAL;
#if defined(SYS_renameat2)
    const long result = syscall(SYS_renameat2, AT_FDCWD, source, AT_FDCWD, destination, kRenameNoReplace);
#elif defined(__NR_renameat2)
    const long result = syscall(__NR_renameat2, AT_FDCWD, source, AT_FDCWD, destination, kRenameNoReplace);
#else
    return -ENOSYS;
#endif
#if defined(SYS_renameat2) || defined(__NR_renameat2)
    return result == 0 ? 0 : -errno;
#endif
}

// Read-only helpers use the target ABI's public NDK constants, never guessed Java flag values.
extern "C" int modify_close_on_exec_flag() {
    return O_CLOEXEC;
}

extern "C" int modify_is_close_on_exec(int descriptor) {
    int flags;
    do { flags = fcntl(descriptor, F_GETFD); } while (flags == -1 && errno == EINTR);
    return flags == -1 ? -errno : ((flags & FD_CLOEXEC) != 0 ? 1 : 0);
}

#ifndef MODIFY_FS_HOST_TEST
namespace {
void failure(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    jclass exception = env->FindClass("java/io/IOException");
    if (exception != nullptr) { env->ThrowNew(exception, message); env->DeleteLocalRef(exception); }
}
bool copyPath(JNIEnv* env, jbyteArray input, std::vector<char>& result) {
    if (input == nullptr) { failure(env, "原子重命名路径为空"); return false; }
    const jsize size = env->GetArrayLength(input);
    if (size <= 0 || static_cast<std::size_t>(size) > kMaximumPath) {
        failure(env, "原子重命名路径长度无效"); return false;
    }
    result.resize(static_cast<std::size_t>(size) + 1);
    env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte*>(result.data()));
    if (env->ExceptionCheck()) return false;
    result[static_cast<std::size_t>(size)] = '\0';
    if (std::memchr(result.data(), '\0', static_cast<std::size_t>(size)) != nullptr || !anchored(result.data())) {
        failure(env, "原子重命名只接受目录句柄和单个安全 UTF-8 文件名"); return false;
    }
    return true;
}
const char* reason(int code) {
    switch (code) {
        case EEXIST:
        case ENOTEMPTY: return "目标已存在，原子重命名未执行，没有覆盖目标文件";
        case ENOSYS:
        case EINVAL:
        case EOPNOTSUPP: return "当前内核或文件系统不支持原子且不覆盖的重命名，已停止操作";
        case ENOENT: return "源文件或目录句柄已失效，请刷新后重试";
        case EBADF:
        case ENOTDIR: return "目录句柄已失效或不是目录，已停止重命名";
        case EACCES:
        case EPERM: return "系统拒绝原子重命名，当前 Shizuku 权限无法修改此位置";
        case EXDEV: return "源和目标不在同一文件系统，无法进行原子重命名";
        case EROFS: return "目标位于只读文件系统，不能重命名";
        case ENOSPC: return "文件系统没有足够空间完成重命名";
        default: return "系统未确认原子重命名完成，请刷新检查";
    }
}

const char* openReason(int code) {
    switch (code) {
        case EEXIST: return "目标已存在，禁止覆盖";
        case ELOOP: return "拒绝跟随符号链接";
        case ENOENT: return "文件或目录已不存在，请刷新";
        case EACCES:
        case EPERM: return "系统拒绝访问；当前系统或厂商仍限制此目录，重复授权无法解除";
        case ENOTDIR: return "路径不是目录，已停止访问";
        case EBADF: return "目录句柄已失效，请刷新";
        case EROFS: return "目标存储为只读";
        case ENOSPC: return "可用空间不足";
        default: return "无法以安全模式打开文件；只支持有效目录和普通文件";
    }
}
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_often591_modify_NativeFiles_openOwnedNative(JNIEnv* env, jclass, jbyteArray input, jint kind) {
    try {
        if (input == nullptr) { failure(env, "文件路径为空"); return nullptr; }
        const jsize size = env->GetArrayLength(input);
        if (size <= 0 || static_cast<std::size_t>(size) > kMaximumRoot) {
            failure(env, "文件路径长度无效"); return nullptr;
        }
        std::vector<char> path(static_cast<std::size_t>(size) + 1);
        env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte*>(path.data()));
        if (env->ExceptionCheck()) return nullptr;
        path[static_cast<std::size_t>(size)] = '\0';
        if (std::memchr(path.data(), '\0', static_cast<std::size_t>(size)) != nullptr) {
            failure(env, "文件路径含无效空字符"); return nullptr;
        }
        // This invokes only the public API-13 adoptFd method, without inspecting private FD fields.
        jclass descriptorClass = env->FindClass("android/os/ParcelFileDescriptor");
        if (descriptorClass == nullptr) return nullptr;
        jmethodID adopt = env->GetStaticMethodID(descriptorClass, "adoptFd", "(I)Landroid/os/ParcelFileDescriptor;");
        if (adopt == nullptr) { env->DeleteLocalRef(descriptorClass); return nullptr; }
        const int descriptor = modify_open_owned(path.data(), kind);
        if (descriptor < 0) {
            env->DeleteLocalRef(descriptorClass);
            const std::string message = std::string(openReason(-descriptor)) + " (errno " + std::to_string(-descriptor) + ")";
            failure(env, message.c_str()); return nullptr;
        }
        jobject owned = env->CallStaticObjectMethod(descriptorClass, adopt, static_cast<jint>(descriptor));
        env->DeleteLocalRef(descriptorClass);
        if (owned == nullptr || env->ExceptionCheck()) { close(descriptor); return nullptr; }
        return owned;
    } catch (const std::bad_alloc&) { failure(env, "安全文件打开准备时内存不足"); }
    catch (...) { failure(env, "安全文件打开发生内部错误"); }
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_often591_modify_NativeFiles_renameNative(JNIEnv* env, jclass,
                                                jbyteArray source, jbyteArray destination) {
    try {
        std::vector<char> from, to;
        if (!copyPath(env, source, from) || !copyPath(env, destination, to)) return;
        const int result = modify_rename_noreplace(from.data(), to.data());
        if (result != 0) {
            const std::string message = std::string(reason(-result)) + " (errno " + std::to_string(-result) + ")";
            failure(env, message.c_str());
        }
    } catch (const std::bad_alloc&) { failure(env, "原子重命名准备时内存不足，未执行替代操作"); }
    catch (...) { failure(env, "原子重命名发生内部错误，未执行替代操作"); }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_often591_modify_NativeFiles_closeOnExecFlagNative(JNIEnv*, jclass) {
    return static_cast<jint>(modify_close_on_exec_flag());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_often591_modify_NativeFiles_isCloseOnExecNative(JNIEnv* env, jclass, jint descriptor) {
    const int result = modify_is_close_on_exec(descriptor);
    if (result < 0) {
        failure(env, "无法读取文件描述符的 close-on-exec 状态，句柄可能已关闭");
        return JNI_FALSE;
    }
    return result == 1 ? JNI_TRUE : JNI_FALSE;
}
#endif
