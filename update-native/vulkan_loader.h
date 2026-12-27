#pragma once

// SIMD must be loadable even on a machine without a Vulkan driver. Resolve
// just the entry points used by the updater, and only on first GPU use.
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include <cstdlib>
#include <stdexcept>
#include <string>
#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#else
#include <dlfcn.h>
#endif

namespace {
PFN_vkGetInstanceProcAddr loadVulkan() {
    // A direct driver path is useful for shader verification on headless CI.
    // In production use the OS loader, or the adjacent MoltenVK library on macOS.
#ifdef _WIN32
    const wchar_t* test = _wgetenv(L"RSPROT_TEST_VULKAN");
    HMODULE module = test
        ? LoadLibraryExW(test, nullptr, LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_SYSTEM32)
        : LoadLibraryExW(L"vulkan-1.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32);
    if (!module) throw std::runtime_error("Cannot load Vulkan. Install the GPU vendor's Vulkan driver");
    auto get = reinterpret_cast<PFN_vkGetInstanceProcAddr>(GetProcAddress(module, "vkGetInstanceProcAddr"));
#else
    const char* test = std::getenv("RSPROT_TEST_VULKAN");
#ifdef __APPLE__
    Dl_info location{};
    if (!dladdr(reinterpret_cast<void*>(&loadVulkan), &location) || !location.dli_fname)
        throw std::runtime_error("Cannot locate RSProt native library");
    std::string path(location.dli_fname);
    path = path.substr(0, path.rfind('/') + 1) + "libMoltenVK.dylib";
    const char* library = path.c_str();
#else
    const char* library = "libvulkan.so.1";
#endif
    auto module = dlopen(test ? test : library, RTLD_NOW | RTLD_LOCAL);
    if (!module) throw std::runtime_error(std::string("Cannot load Vulkan: ") + dlerror());
    auto get = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(module, "vkGetInstanceProcAddr"));
#endif
    if (!get) throw std::runtime_error("Vulkan runtime has no vkGetInstanceProcAddr");
    return get;
}

// Keep the module loaded for the process lifetime, like the JNI library.
// Instance dispatch is sufficient for our single device and compute queue.
class VulkanLoader {
protected:
    PFN_vkGetInstanceProcAddr get = loadVulkan();
    template<class T>
    T resolve(VkInstance instance, const char* name) {
        auto address = get(instance, name);
        if (!address) throw std::runtime_error(std::string("Missing Vulkan entry point: ") + name);
        return reinterpret_cast<T>(address);
    }
#define RSPROT_VK_FUNCTIONS(F) \
    F(vkDestroyInstance) F(vkEnumeratePhysicalDevices) F(vkEnumerateDeviceExtensionProperties) \
    F(vkGetPhysicalDeviceProperties) F(vkGetPhysicalDeviceProperties2) \
    F(vkGetPhysicalDeviceMemoryProperties) F(vkGetPhysicalDeviceQueueFamilyProperties) \
    F(vkCreateDevice) F(vkDestroyDevice) F(vkGetDeviceQueue) F(vkDeviceWaitIdle) \
    F(vkCreateBuffer) F(vkGetBufferMemoryRequirements) F(vkAllocateMemory) F(vkBindBufferMemory) \
    F(vkMapMemory) F(vkUnmapMemory) F(vkDestroyBuffer) F(vkFreeMemory) \
    F(vkCreateDescriptorSetLayout) F(vkDestroyDescriptorSetLayout) \
    F(vkCreateDescriptorPool) F(vkDestroyDescriptorPool) F(vkAllocateDescriptorSets) F(vkUpdateDescriptorSets) \
    F(vkCreatePipelineLayout) F(vkDestroyPipelineLayout) F(vkCreateShaderModule) F(vkDestroyShaderModule) \
    F(vkCreateComputePipelines) F(vkDestroyPipeline) F(vkCreateCommandPool) F(vkDestroyCommandPool) \
    F(vkResetCommandPool) F(vkAllocateCommandBuffers) F(vkBeginCommandBuffer) F(vkEndCommandBuffer) \
    F(vkCmdCopyBuffer) F(vkCmdFillBuffer) F(vkCmdPipelineBarrier) F(vkCmdBindPipeline) \
    F(vkCmdBindDescriptorSets) F(vkCmdPushConstants) F(vkCmdDispatch) F(vkQueueSubmit) \
    F(vkCreateFence) F(vkDestroyFence) F(vkWaitForFences) F(vkResetFences) \
    F(vkCreateQueryPool) F(vkDestroyQueryPool) F(vkCmdResetQueryPool) F(vkCmdWriteTimestamp) F(vkGetQueryPoolResults)
#define DECLARE(name) PFN_##name name{};
    RSPROT_VK_FUNCTIONS(DECLARE)
#undef DECLARE
    void bind(VkInstance instance) {
#define BIND(name) name = resolve<PFN_##name>(instance, #name);
        RSPROT_VK_FUNCTIONS(BIND)
#undef BIND
    }
#undef RSPROT_VK_FUNCTIONS
};
} // namespace
