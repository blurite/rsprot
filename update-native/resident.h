// Part of Gpu. All methods run under the same mutex and use its one compute queue.
private:
    VkDescriptorSetLayout sceneBindings{};
    VkPipelineLayout sceneLayout{};
    VkDescriptorPool scenePool{};
    VkDescriptorSet sceneSets[8]{};
    VkPipeline passes[6]{};
    uint32_t timestampBits{};
    float timestampPeriod{};
    VkQueryPool timestamps{};

    void stamp(uint32_t index) {
        if (timestamps) vkCmdWriteTimestamp(commands, index ? VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT :
            VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, timestamps, index);
    }

    bool sceneReady = false;

    template<size_t N>
    void compile(int index, const uint32_t (&code)[N]) {
        VkShaderModuleCreateInfo source{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        source.codeSize = sizeof(code);
        source.pCode = code;
        VkShaderModule module;
        check(vkCreateShaderModule(device, &source, nullptr, &module));
        VkComputePipelineCreateInfo cs{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cs.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        cs.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        cs.stage.module = module;
        cs.stage.pName = "main";
        cs.layout = sceneLayout;
        VkResult result = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &cs, nullptr, &passes[index]);
        vkDestroyShaderModule(device, module, nullptr);
        check(result);
    }

    void createScene() {
        VkPhysicalDeviceSubgroupProperties groups{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES};
        VkPhysicalDeviceProperties2 info{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2};
        info.pNext = &groups;
        vkGetPhysicalDeviceProperties2(physical, &info);
        const auto features = VK_SUBGROUP_FEATURE_ARITHMETIC_BIT | VK_SUBGROUP_FEATURE_SHUFFLE_RELATIVE_BIT |
                              VK_SUBGROUP_FEATURE_BALLOT_BIT;
        const auto& limits = info.properties.limits;
        if (info.properties.apiVersion < VK_API_VERSION_1_1 || limits.maxComputeSharedMemorySize < 32768)
            throw std::runtime_error("Resident updates require Vulkan 1.1 and 32 KiB compute shared memory");
        const bool warp = limits.maxComputeWorkGroupInvocations >= 256 && limits.maxComputeWorkGroupSize[0] >= 256 &&
            info.properties.vendorID == 0x10de && groups.subgroupSize == 32 &&
            (groups.supportedStages & VK_SHADER_STAGE_COMPUTE_BIT) &&
            (groups.supportedOperations & features) == features && !std::getenv("RSPROT_PORTABLE");
        VkDescriptorSetLayoutBinding entries[3]{};
        for (uint32_t i = 0; i < 3; ++i)
            entries[i] = {i, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr};
        VkDescriptorSetLayoutCreateInfo desc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        desc.bindingCount = 3;
        desc.pBindings = entries;
        check(vkCreateDescriptorSetLayout(device, &desc, nullptr, &sceneBindings));
        VkPushConstantRange range{VK_SHADER_STAGE_COMPUTE_BIT, 0, 8};
        VkPipelineLayoutCreateInfo lp{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        lp.setLayoutCount = lp.pushConstantRangeCount = 1;
        lp.pPushConstantRanges = &range;
        lp.pSetLayouts = &sceneBindings;
        check(vkCreatePipelineLayout(device, &lp, nullptr, &sceneLayout));
        VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 24};
        VkDescriptorPoolCreateInfo dp{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        dp.maxSets = 8;
        dp.poolSizeCount = 1;
        dp.pPoolSizes = &size;
        check(vkCreateDescriptorPool(device, &dp, nullptr, &scenePool));
        compile(0, clearCode);
        compile(1, changePlayersCode);
        compile(2, changeNpcsCode);
        compile(3, zonesCode);
        if (warp) {
            compile(4, warpPlayersCode);
            compile(5, warpNpcsCode);
        } else {
            compile(4, playersCode);
            compile(5, npcsCode);
        }
        // 5 changes, 6/7 actor tables, 8/9 viewer history, 10..13 leased
        // output pairs, 14 one-time staging for a JVM history import.
        allocate(5, inputBytes);
        allocate(6, 2048 * (24 + 448 + 65 + 3) * 4);
        allocate(7, (2048 * 12 + 65536 * (76 + 28 + 64) + 32768 * 516) * 4);
        allocate(8, playerBytes);
        allocate(9, npcBytes);
        for (int i = 10; i < 14; ++i) allocate(i, frameBytes);
        allocate(14, playerBytes + npcBytes);
        constexpr int indices[][3] = {
            {7,5,6}, {6,5,7}, {7,5,6}, {7,5,6},
            {6,8,10}, {7,9,11}, {6,8,12}, {7,9,13}
        };
        for (int i = 0; i < 8; ++i) {
            VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
            alloc.descriptorPool = scenePool;
            alloc.descriptorSetCount = 1;
            alloc.pSetLayouts = &sceneBindings;
            check(vkAllocateDescriptorSets(device, &alloc, &sceneSets[i]));
            for (uint32_t j = 0; j < 3; ++j) {
                VkDescriptorBufferInfo b{buffers[indices[i][j]], 0, VK_WHOLE_SIZE};
                VkWriteDescriptorSet w{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
                w.dstSet = sceneSets[i];
                w.dstBinding = j;
                w.descriptorCount = 1;
                w.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
                w.pBufferInfo = &b;
                vkUpdateDescriptorSets(device, 1, &w, 0, nullptr);
            }
        }
        if (timestampBits && std::getenv("RSPROT_PROFILE")) {
            VkQueryPoolCreateInfo q{VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO};
            q.queryCount = 6;
            q.queryType = VK_QUERY_TYPE_TIMESTAMP;
            check(vkCreateQueryPool(device, &q, nullptr, &timestamps));
        }
        sceneReady = true;
    }

    void computeBarrier() {
        VkMemoryBarrier b{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
        b.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
        vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                             0, 1, &b, 0, nullptr, 0, nullptr);
    }

    void runPass(int index, uint32_t groups, uint32_t offset = 0, uint32_t count = 0, int slot = 0) {
        if (!groups) return;
        uint32_t args[] = {offset, count};
        vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, passes[index]);
        vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, sceneLayout, 0, 1,
                                &sceneSets[index + slot * 2], 0, nullptr);
        vkCmdPushConstants(commands, sceneLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(args), args);
        vkCmdDispatch(commands, groups, 1, 1);
    }

public:
    static constexpr uint32_t playerBytes = 2048 * 2048 * 4;
    static constexpr uint32_t npcBytes = 2048 * 150 * 4;
    static constexpr uint32_t frameBytes = 2048 * (528 + 40064);

    void* resident(const uint32_t* src, uint32_t bytes, uint32_t players, uint32_t npcs,
                   const void* seed, uint32_t slot) {
        std::lock_guard<std::mutex> guard(mutex);
        const bool playersOnly = npcs == 0x80000000u;
        if (playersOnly) npcs = 0;
        const uint32_t npcOffset = 2 + players * 16;
        if (slot > 1 || (seed && !players) || players > 2047 || npcs > 65535 || bytes > inputBytes ||
            bytes % 4 || bytes / 4 < npcOffset + 12 * npcs)
            throw std::invalid_argument("Invalid resident scene");
        for (uint32_t i = 0; i < players; ++i) {
            auto record = src + 2 + i * 16;
            if (!record[0] || record[0] > 2047 || record[14] > 144 || (record[1] >> 26) > 9 ||
                record[13] < ((record[1] >> 26) + 3) / 4 ||
                uint64_t(record[13]) * 4 + record[14] > bytes)
                throw std::invalid_argument("Invalid player change");
        }
        for (uint32_t i = 0; i < npcs; ++i)
            if (src[npcOffset + i * 12] >= 65535) throw std::invalid_argument("Invalid NPC change");
        if (!sceneReady) createScene();
        std::memcpy(mapped[0], src, bytes);
        check(vkResetCommandPool(device, pool, 0));
        VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        check(vkBeginCommandBuffer(commands, &begin));
        if (timestamps) vkCmdResetQueryPool(commands, timestamps, 0, 6);
        stamp(0);
        if (seed) {
            std::memcpy(mapped[14], seed, playerBytes + (playersOnly ? 0 : npcBytes));
            VkBufferCopy p{0, 0, playerBytes}, n{playerBytes, 0, npcBytes};
            vkCmdCopyBuffer(commands, buffers[14], buffers[8], 1, &p);
            if (!playersOnly) vkCmdCopyBuffer(commands, buffers[14], buffers[9], 1, &n);
            for (int i = 6; i <= (playersOnly ? 6 : 7); ++i) vkCmdFillBuffer(commands, buffers[i], 0, VK_WHOLE_SIZE, 0);
        }
        VkBufferCopy delta{0, 0, bytes};
        vkCmdCopyBuffer(commands, buffers[0], buffers[5], 1, &delta);
        computeBarrier();
        stamp(1);
        if (!seed && !playersOnly) runPass(0, 512);
        runPass(1, (players + 127) / 128, 2, players);
        computeBarrier();
        if (npcs) {
            runPass(2, (npcs + 127) / 128, npcOffset, npcs);
            computeBarrier();
        }
        stamp(2);
        if (npcs) {
            runPass(3, 32768, 256);
            computeBarrier();
        }
        stamp(3);
        runPass(4, 2047, 0, 0, slot);
        stamp(4);
        // Only profiling needs a hard boundary between the independent packet passes.
        if (timestamps && !playersOnly)
            vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                                 0, 0, nullptr, 0, nullptr, 0, nullptr);
        if (!playersOnly) runPass(5, 2047, 0, 0, slot);
        stamp(5);
        finishCommands();
        if (timestamps) {
            uint64_t ticks[6];
            check(vkGetQueryPoolResults(device, timestamps, 0, 6, sizeof(ticks), ticks, sizeof(uint64_t),
                                        VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WAIT_BIT));
            auto ns = [&](int i) {
                return double((ticks[i] - ticks[i - 1]) & (UINT64_MAX >> (64 - timestampBits))) * timestampPeriod;
            };
            std::fprintf(stderr, "device,%.0f,%.0f,%.0f,%.0f,%.0f\n", ns(1), ns(2), ns(3), ns(4), ns(5));
        }
        return mapped[10 + slot * 2];
    }

    void* npcFrame(uint32_t slot) {
        if (!sceneReady || slot > 1) throw std::invalid_argument("Invalid output slot");
        return mapped[11 + slot * 2];
    }
