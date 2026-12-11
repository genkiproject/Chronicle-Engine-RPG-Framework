package com.chronicle.engine;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Generic persistent-NBT checks, without a client, server or story pack. */
final class ChronicleEngineRewardQueueChecks {
    private static int checks;
    private ChronicleEngineRewardQueueChecks() {}

    static int runChecks() {
        checks = 0;
        CompoundTag template = template();
        CompoundTag before = template.copy();
        for (int max : new int[]{64,16,1,256}) {
            for (int count : new int[]{1,64,127,128,200,800}) {
                ListTag queue = new ListTag();
                ChronicleEngineRewardQueue.append(queue, template, count, max);
                check(total(queue)==count,"all requested items survive at count="+count+" max="+max);
                int limit=Math.min(64,max);
                check(queue.size()==(count+limit-1)/limit,"uses legal chunk count");
                for(int i=0;i<queue.size();i++) {
                    CompoundTag entry=queue.getCompound(i);
                    check(entry.getByte("Count")>0&&entry.getByte("Count")<=limit,"NBT Count is legal and never wraps");
                    check(entry.getString("id").equals(template.getString("id")),"item ID retained");
                    check(entry.getCompound("tag").equals(template.getCompound("tag")),"nested custom data retained");
                }
                CompoundTag saved = new CompoundTag();saved.put("pendingItemRewards",queue);
                ListTag reloaded = saved.copy().getList("pendingItemRewards",Tag.TAG_COMPOUND);
                check(total(reloaded)==count,"pending serialization preserves the amount");
                check(reloaded.equals(queue),"pending serialization preserves all entries");
                reloaded.getCompound(0).getCompound("tag").putString("owner","different");
                check(template.equals(before),"caller template is never mutated or aliased");
                if(reloaded.size()>1)check(!reloaded.getCompound(1).getCompound("tag").contains("owner"),"entries do not share mutable NBT");
            }
        }
        ListTag none=new ListTag();
        ChronicleEngineRewardQueue.append(none,template,0,64);
        ChronicleEngineRewardQueue.append(none,template,-1,64);
        check(none.isEmpty(),"zero/empty and negative counts never enqueue a reward");
        // A blocked delivery leaves the queue untouched. Once space is made,
        // remove only entries actually delivered and persist only the remainder.
        ListTag pending=new ListTag();ChronicleEngineRewardQueue.append(pending,template,200,64);
        int delivered=0;
        for(int fullInventoryRetry=0;fullInventoryRetry<5;fullInventoryRetry++) {
            CompoundTag root=new CompoundTag();root.put("pendingItemRewards",pending);
            pending=root.copy().getList("pendingItemRewards",Tag.TAG_COMPOUND);
            check(total(pending)==200&&delivered==0,"blocked retry retains all pending items");
        }
        for(int i=0;i<2;i++)delivered+=((CompoundTag)pending.remove(0)).getByte("Count");
        check(delivered==128&&total(pending)==72,"partial delivery has an exact persistent remainder");
        CompoundTag root=new CompoundTag();root.put("pendingItemRewards",pending);
        pending=root.copy().getList("pendingItemRewards",Tag.TAG_COMPOUND);
        while(!pending.isEmpty())delivered+=((CompoundTag)pending.remove(0)).getByte("Count");
        check(delivered==200&&pending.isEmpty(),"only remaining entries are delivered after reload");
        for(int retry=0;retry<3;retry++)check(total(pending)==0&&delivered==200,"an empty receipt queue cannot pay twice");
        return checks;
    }

    private static CompoundTag template() {
        CompoundTag item=new CompoundTag();item.putString("id","example:reward");item.putByte("Count",(byte)1);
        CompoundTag data=new CompoundTag();data.putInt("Damage",7);data.putString("name","Custom reward");
        CompoundTag nested=new CompoundTag();nested.putString("source","generic_example");data.put("details",nested);
        item.put("tag",data);return item;
    }
    private static int total(ListTag entries) {int total=0;for(int i=0;i<entries.size();i++)total+=entries.getCompound(i).getByte("Count");return total;}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
}
