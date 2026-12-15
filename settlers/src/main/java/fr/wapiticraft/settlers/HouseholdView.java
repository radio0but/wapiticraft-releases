package fr.wapiticraft.settlers;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Vanilla-looking synchronized display. None of its slots can be inserted, swapped, copied, or extracted. */
final class HouseholdView extends ChestMenu {
    private static final int PAGE_SIZE=45, PREV=45, NEXT=53;
    private final HouseholdStock stock;
    private final SimpleContainer preview;
    private int page;
    HouseholdView(int id,Inventory inv,HouseholdStock stock){this(id,inv,stock,new SimpleContainer(54));}
    private HouseholdView(int id,Inventory inv,HouseholdStock stock,SimpleContainer preview){
        super(MenuType.GENERIC_9x6,id,inv,preview,6);
        this.stock=stock;this.preview=preview; refresh();
    }
    private ItemStack label(Item item,String key,Object... args){
        var display=new ItemStack(item);
        display.set(DataComponents.CUSTOM_NAME,Component.translatable(key,args));
        return display;
    }
    private void refresh(){
        if(stock==null)return;
        var items=stock.visible();
        int last=Math.max(0,(items.size()-1)/PAGE_SIZE);
        page=Math.clamp(page,0,last);
        for(int i=0;i<PAGE_SIZE;i++){
            int index=page*PAGE_SIZE+i;
            preview.setItem(i,index<items.size()?items.get(index):ItemStack.EMPTY);
        }
        preview.setItem(PREV,page>0?label(Items.ARROW,"settlers.home.prev"):ItemStack.EMPTY);
        preview.setItem(NEXT,page<last?label(Items.ARROW,"settlers.home.next"):ItemStack.EMPTY);
        preview.setItem(49,stock.fridge()?label(Items.PAPER,"settlers.home.reserve",stock.foodCount(),HouseholdStock.CAPACITY)
            :label(Items.BOOK,"settlers.home.page",page+1,last+1));
    }
    @Override public boolean stillValid(Player p){
        var level=stock.getLevel();
        var at=stock.getBlockPos();
        return !stock.isRemoved()&&p.level()==level&&level.getBlockEntity(at)==stock
            &&p.distanceToSqr(Vec3.atCenterOf(at))<=64;
    }
    @Override public ItemStack quickMoveStack(Player p,int slot){return ItemStack.EMPTY;}
    @Override public boolean canTakeItemForPickAll(ItemStack stack,net.minecraft.world.inventory.Slot slot){return false;}
    @Override public boolean canDragTo(net.minecraft.world.inventory.Slot slot){return false;}
    @Override public void clicked(int slot,int button,ClickType type,Player p){
        if(type==ClickType.PICKUP&&(slot==PREV||slot==NEXT)&&!preview.getItem(slot).isEmpty()){
            page+=slot==PREV?-1:1;
            refresh();super.broadcastChanges();
        }
    }
    @Override public void broadcastChanges(){refresh();super.broadcastChanges();}
}
