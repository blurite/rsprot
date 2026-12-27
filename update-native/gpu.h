#pragma once
#include "vulkan_loader.h"
#include <mutex>
#include <memory>
#include <algorithm>
#include <cstdlib>
#include <cstdio>
#include "pack.h"
#include "clear.h"
#include "changePlayers.h"
#include "changeNpcs.h"
#include "zones.h"
#include "players.h"
#include "npcs.h"
#include "warpPlayers.h"
#include "warpNpcs.h"


namespace {
void check(VkResult status) {
    if (status != VK_SUCCESS)
        throw std::runtime_error("RSProt Vulkan error " + std::to_string(status));
}

// A single ordered queue and persistently mapped staging buffers shared by independent
// protocol instances. No native pointer is retained to JVM memory or to a Netty packet.
class Gpu : private VulkanLoader {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    uint32_t family{};
    VkQueue queue{};
    VkBuffer buffers[15]{};
    VkDeviceMemory memory[15]{};
    void* mapped[15]{};
    // 0 staging, 1 generic bit streams, 2 and 3 independently leased packet frames,
    // 4 persistent device-local actor descriptors, masks and ordered membership rows.
    std::vector<uint8_t> previous;
    std::vector<VkBufferCopy> changes;
    VkShaderModule shader{};
    VkDescriptorSetLayout bindings{};
    VkPipelineLayout layout{};
    VkPipeline pipeline{};
    VkDescriptorPool sets{};
    VkDescriptorSet set{};
    VkCommandPool pool{};
    VkCommandBuffer commands{};
    VkFence fence{};
    std::mutex mutex;

    void selectDevice() {
        uint32_t count = 0;
        check(vkEnumeratePhysicalDevices(instance, &count, nullptr));
        std::vector<VkPhysicalDevice> devices(count);
        if (count) check(vkEnumeratePhysicalDevices(instance, &count, devices.data()));
        for (auto candidate : devices) {
            VkPhysicalDeviceProperties props;
            vkGetPhysicalDeviceProperties(candidate, &props);
            if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU &&
                !std::getenv("RSPROT_TEST_VULKAN") && !std::getenv("RSPROT_ALLOW_SOFTWARE")) continue;
            if (props.apiVersion < VK_API_VERSION_1_1 || props.limits.maxComputeSharedMemorySize < 32768 ||
                props.limits.maxComputeWorkGroupInvocations < 128 || props.limits.maxComputeWorkGroupSize[0] < 128)
                continue;
            uint32_t n;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &n, nullptr);
            std::vector<VkQueueFamilyProperties> families(n);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, &n, families.data());
            for (uint32_t i = 0; i < n; ++i) {
                if (!(families[i].queueFlags & VK_QUEUE_COMPUTE_BIT)) continue;
                physical = candidate;
                family = i;
                timestampBits = families[i].timestampValidBits;
                timestampPeriod = props.limits.timestampPeriod;
                std::memcpy(name, props.deviceName, sizeof(name));
                if (props.deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) return;
                break;
            }
        }
        if (!physical) throw std::runtime_error("No compatible Vulkan 1.1 compute device with 32 KiB shared memory and 128 threads");
    }

    void allocate(int i, uint32_t bytes) {
        VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        info.size = bytes;
        info.usage = VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        const bool local = i >= 4 && i <= 9;
        if (i == 0 || i == 14) info.usage |= VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        if (local) info.usage |= VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        check(vkCreateBuffer(device, &info, nullptr, &buffers[i]));
        VkMemoryRequirements req;
        vkGetBufferMemoryRequirements(device, buffers[i], &req);
        VkPhysicalDeviceMemoryProperties props;
        vkGetPhysicalDeviceMemoryProperties(physical, &props);
        const VkMemoryPropertyFlags flags = local ? VkMemoryPropertyFlags(VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) :
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        uint32_t index = UINT32_MAX;
        for (uint32_t j = 0; j < props.memoryTypeCount; ++j) {
            auto bits = props.memoryTypes[j].propertyFlags;
            if ((req.memoryTypeBits & (1u << j)) && (bits & flags) == flags) {
                index = j;
                if (local || (bits & VK_MEMORY_PROPERTY_HOST_CACHED_BIT)) break;
            }
        }
        if (index == UINT32_MAX) throw std::runtime_error("No compatible Vulkan memory");
        VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        alloc.allocationSize = req.size;
        alloc.memoryTypeIndex = index;
        check(vkAllocateMemory(device, &alloc, nullptr, &memory[i]));
        check(vkBindBufferMemory(device, buffers[i], memory[i], 0));
        if (!local) check(vkMapMemory(device, memory[i], 0, bytes, 0, &mapped[i]));
    }

public:
    static constexpr uint32_t inputBytes = 16 * 1024 * 1024;
    static constexpr uint32_t outputBytes = 8 * 1024 * 1024;
    char name[VK_MAX_PHYSICAL_DEVICE_NAME_SIZE]{};

    void initialize() {
        VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        VkApplicationInfo application{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        application.apiVersion = VK_API_VERSION_1_1;
        info.pApplicationInfo = &application;
        const auto enumerate = resolve<PFN_vkEnumerateInstanceExtensionProperties>(
            nullptr, "vkEnumerateInstanceExtensionProperties");
        uint32_t count = 0;
        check(enumerate(nullptr, &count, nullptr));
        std::vector<VkExtensionProperties> extensions(count);
        check(enumerate(nullptr, &count, extensions.data()));
        const char* portability = VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME;
        for (const auto& extension : extensions) {
            if (std::strcmp(extension.extensionName, portability) != 0) continue;
            info.flags |= VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR;
            info.enabledExtensionCount = 1;
            info.ppEnabledExtensionNames = &portability;
        }
        auto create = resolve<PFN_vkCreateInstance>(nullptr, "vkCreateInstance");
        check(create(&info, nullptr, &instance));
        bind(instance);
        selectDevice();
        float priority = 1;
        VkDeviceQueueCreateInfo q{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        q.queueFamilyIndex = family;
        q.queueCount = 1;
        q.pQueuePriorities = &priority;
        VkDeviceCreateInfo dev{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        dev.queueCreateInfoCount = 1;
        dev.pQueueCreateInfos = &q;
        // MoltenVK exposes this extension on portability devices.
        check(vkEnumerateDeviceExtensionProperties(physical, nullptr, &count, nullptr));
        extensions.resize(count);
        check(vkEnumerateDeviceExtensionProperties(physical, nullptr, &count, extensions.data()));
        const char* subset = "VK_KHR_portability_subset";
        for (const auto& extension : extensions) {
            if (std::strcmp(extension.extensionName, subset) != 0) continue;
            dev.enabledExtensionCount = 1;
            dev.ppEnabledExtensionNames = &subset;
        }
        check(vkCreateDevice(physical, &dev, nullptr, &device));
        vkGetDeviceQueue(device, family, 0, &queue);
        allocate(0, inputBytes);
        allocate(1, outputBytes);
        allocate(2, 4096 * (8192 + 4));
        allocate(3, 4096 * (8192 + 4));
        allocate(4, inputBytes);

        VkDescriptorSetLayoutBinding entries[2]{};
        for (uint32_t i = 0; i < 2; ++i)
            entries[i] = {i, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr};
        VkDescriptorSetLayoutCreateInfo desc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        desc.bindingCount = 2;
        desc.pBindings = entries;
        check(vkCreateDescriptorSetLayout(device, &desc, nullptr, &bindings));
        VkPipelineLayoutCreateInfo lp{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        lp.setLayoutCount = 1;
        lp.pSetLayouts = &bindings;
        check(vkCreatePipelineLayout(device, &lp, nullptr, &layout));
        VkShaderModuleCreateInfo source{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        source.codeSize = sizeof(packCode);
        source.pCode = packCode;
        check(vkCreateShaderModule(device, &source, nullptr, &shader));
        VkComputePipelineCreateInfo cs{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cs.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        cs.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        cs.stage.module = shader;
        cs.stage.pName = "main";
        cs.layout = layout;
        check(vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &cs, nullptr, &pipeline));

        VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 2};
        VkDescriptorPoolCreateInfo dp{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        dp.maxSets = dp.poolSizeCount = 1;
        dp.pPoolSizes = &size;
        check(vkCreateDescriptorPool(device, &dp, nullptr, &sets));
        VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        alloc.descriptorPool = sets;
        alloc.descriptorSetCount = 1;
        alloc.pSetLayouts = &bindings;
        check(vkAllocateDescriptorSets(device, &alloc, &set));
        VkCommandPoolCreateInfo cp{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        cp.queueFamilyIndex = family;
        check(vkCreateCommandPool(device, &cp, nullptr, &pool));
        VkCommandBufferAllocateInfo cb{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        cb.commandPool = pool;
        cb.commandBufferCount = 1;
        check(vkAllocateCommandBuffers(device, &cb, &commands));
        VkFenceCreateInfo f{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        check(vkCreateFence(device, &f, nullptr, &fence));
    }

    void submit(const uint32_t* src, int rows, void* dst) {
        std::lock_guard<std::mutex> guard(mutex);
        if (rows <= 0 || rows > 16384) throw std::invalid_argument("Invalid row count");
        uint64_t in = 16384 * 16, out = 0;
        for (int i = 0; i < rows; ++i) {
            const uint32_t* row = src + 4 * i;
            if (row[0] != in / 4 || row[2] != out / 4)
                throw std::invalid_argument("Invalid packet offsets");
            in += 8ull * row[1];
            out += (uint64_t(row[3]) + 3) & ~3ull;
        }
        if (in > inputBytes || out > outputBytes) throw std::invalid_argument("Oversized packet batch");
        std::memcpy(mapped[0], src, in);
        dispatch(0, 1, rows);
        std::memcpy(dst, mapped[1], out);
    }

    void* stable(const uint32_t* src, int bytes, int rows, int frame) {
        std::lock_guard<std::mutex> guard(mutex);
        if (frame < 0 || frame > 1 || bytes < 65536 || bytes % 4 || uint32_t(bytes) > inputBytes ||
            rows <= 0 || rows > 4094 || src[0] != UINT32_MAX)
            throw std::invalid_argument("Invalid stable batch");
        for (int i = 0; i < rows; ++i) {
            const uint32_t* row = src + 4 + 4 * i;
            if (row[1] > 256 || uint64_t(row[0]) * 4 + row[1] * 2 > uint32_t(bytes))
                throw std::invalid_argument("Invalid local list");
        }
        // A byte-exact shadow allows arbitrary actor ids, list changes and new codecs.
        // Coalesce adjacent changed 256-byte blocks into one VkBufferCopy each. A
        // generic submit between frames can reuse staging without touching this state.
        const auto* source = reinterpret_cast<const uint8_t*>(src);
        const auto valid = previous.size();
        previous.resize(bytes);
        changes.clear();
        uint32_t uploaded = 0;
        for (uint32_t i = 0; i < uint32_t(bytes); i += 256) {
            const uint32_t n = std::min(256u, uint32_t(bytes) - i);
            if (i + n <= valid && !std::memcmp(source + i, previous.data() + i, n)) continue;
            if (!changes.empty() && changes.back().dstOffset + changes.back().size == i)
                changes.back().size += n;
            else
                changes.push_back({uploaded, i, n});
            uploaded += n;
        }
        for (auto& delta : changes) {
            std::memcpy(static_cast<uint8_t*>(mapped[0]) + delta.srcOffset,
                        source + delta.dstOffset, delta.size);
            std::memcpy(previous.data() + delta.dstOffset, source + delta.dstOffset, delta.size);
        }
        try {
            dispatch(4, 2 + frame, rows);
        } catch (...) {
            previous.clear();
            throw;
        }
        auto result = static_cast<uint32_t*>(mapped[2 + frame]);
        result[4095] = uploaded;
        return result;
    }

    void dispatch(int input, int output, int rows) {
        check(vkResetCommandPool(device, pool, 0));
        for (uint32_t i = 0; i < 2; ++i) {
            VkDescriptorBufferInfo b{buffers[i ? output : input], 0, VK_WHOLE_SIZE};
            VkWriteDescriptorSet w{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
            w.dstSet = set;
            w.dstBinding = i;
            w.descriptorCount = 1;
            w.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            w.pBufferInfo = &b;
            vkUpdateDescriptorSets(device, 1, &w, 0, nullptr);
        }
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        check(vkBeginCommandBuffer(commands, &begin));
        if (input == 4 && !changes.empty()) {
            vkCmdCopyBuffer(commands, buffers[0], buffers[4], uint32_t(changes.size()), changes.data());
            VkMemoryBarrier uploaded{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
            uploaded.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            uploaded.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
            vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                                 0, 1, &uploaded, 0, nullptr, 0, nullptr);
        }
        vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
        vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, &set, 0, nullptr);
        vkCmdDispatch(commands, rows, 1, 1);
        finishCommands();
    }

    void finishCommands() {
        VkMemoryBarrier barrier{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        barrier.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        barrier.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
        vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                             0, 1, &barrier, 0, nullptr, 0, nullptr);
        check(vkEndCommandBuffer(commands));
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &commands;
        check(vkResetFences(device, 1, &fence));
        check(vkQueueSubmit(queue, 1, &submit, fence));
        check(vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX));
    }

#include "resident.h"

    ~Gpu() {
        if (device) {
            vkDeviceWaitIdle(device);
            vkDestroyFence(device, fence, nullptr);
            vkDestroyCommandPool(device, pool, nullptr);
            vkDestroyDescriptorPool(device, sets, nullptr);
            vkDestroyPipeline(device, pipeline, nullptr);
            vkDestroyShaderModule(device, shader, nullptr);
            vkDestroyPipelineLayout(device, layout, nullptr);
            vkDestroyDescriptorSetLayout(device, bindings, nullptr);
            vkDestroyQueryPool(device, timestamps, nullptr);
            vkDestroyDescriptorPool(device, scenePool, nullptr);
            for (auto pass : passes) vkDestroyPipeline(device, pass, nullptr);
            vkDestroyPipelineLayout(device, sceneLayout, nullptr);
            vkDestroyDescriptorSetLayout(device, sceneBindings, nullptr);
            for (int i = 0; i < 15; ++i) {
                if (mapped[i]) vkUnmapMemory(device, memory[i]);
                vkDestroyBuffer(device, buffers[i], nullptr);
                vkFreeMemory(device, memory[i], nullptr);
            }
            vkDestroyDevice(device, nullptr);
        }
        if (instance && vkDestroyInstance) vkDestroyInstance(instance, nullptr);
    }
};

#ifdef _WIN32
// Destroying a Vulkan device joins driver threads. Windows has already
// stopped those threads when it runs DLL destructors at process exit.
// Clean up on class-loader unload, outside the Windows loader lock.
Gpu* windowsDevice = nullptr;
#endif

Gpu& device() {
    static auto value = [] {
        auto gpu = std::make_unique<Gpu>();
        gpu->initialize();
#ifdef _WIN32
        windowsDevice = gpu.release();
        return windowsDevice;
#else
        return gpu;
#endif
    }();
    return *value;
}
} // namespace

#ifdef _WIN32
extern "C" JNIEXPORT void JNICALL JNI_OnUnload(JavaVM*, void*) {
    delete windowsDevice;
    windowsDevice = nullptr;
}
#endif
