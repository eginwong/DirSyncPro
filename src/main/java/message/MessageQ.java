package dirsyncpro.message;

import dirsyncpro.Const.IconKey;
import java.util.HashMap;

/** Represents a bounded queue of Messages for the UI. */
public class MessageQ {
  private static final int MAX_MESSAGES = 50_000;
  private static final int INITIAL_CAPACITY = 256;

  private Message[] messagesQ = new Message[0];
  private int messageHead;
  private int messageCount;
  private int[] messagesQViewFiltered;
  private int viewFilteredHead;
  private int viewFilteredCount;
  private HashMap<IconKey, Boolean> viewFilterMode;
  private boolean viewFiltered;

  public MessageQ() {
    initMessageQViewFilter();
  }

  /** Initializes the view filter modes to their defaults. */
  public synchronized void initMessageQViewFilter() {
    viewFilterMode = new HashMap<IconKey, Boolean>();
    viewFilterMode.put(IconKey.Info, true);
    viewFilterMode.put(IconKey.Warning, true);
    viewFilterMode.put(IconKey.Error, true);
    viewFilterMode.put(IconKey.File, true);
    viewFilter();
  }

  public synchronized boolean add(Message message) {
    if (messageCount < MAX_MESSAGES) {
      ensureMessageCapacity(messageCount + 1);
    }

    int slot;
    if (messageCount == MAX_MESSAGES) {
      slot = messageHead;
      if (viewFiltered
          && viewFilteredCount > 0
          && messagesQViewFiltered[viewFilteredHead] == slot) {
        viewFilteredHead = (viewFilteredHead + 1) % messagesQViewFiltered.length;
        viewFilteredCount--;
      }
      messageHead = (messageHead + 1) % messagesQ.length;
    } else {
      slot = (messageHead + messageCount) % messagesQ.length;
      messageCount++;
    }

    messagesQ[slot] = message;
    if (viewFiltered && matchesViewFilter(message)) {
      addFilteredSlot(slot);
    }
    return true;
  }

  public synchronized int viewSize() {
    return viewFiltered ? viewFilteredCount : messageCount;
  }

  public synchronized Message getFilteredView(int index) {
    if (index < 0 || index >= viewSize()) {
      throw new IndexOutOfBoundsException("MessageQ index: " + index);
    }
    if (viewFiltered) {
      int slot = messagesQViewFiltered[(viewFilteredHead + index) % messagesQViewFiltered.length];
      return messagesQ[slot];
    }
    return messagesQ[(messageHead + index) % messagesQ.length];
  }

  public synchronized void viewFilter() {
    if (getMessagesQViewFilterMode(IconKey.Info)
        && getMessagesQViewFilterMode(IconKey.Warning)
        && getMessagesQViewFilterMode(IconKey.Error)
        && getMessagesQViewFilterMode(IconKey.File)) {
      viewFiltered = false;
      messagesQViewFiltered = null;
      viewFilteredHead = 0;
      viewFilteredCount = 0;
      return;
    }

    viewFiltered = true;
    viewFilteredHead = 0;
    viewFilteredCount = 0;
    messagesQViewFiltered = new int[0];
    for (int i = 0; i < messageCount; i++) {
      int slot = (messageHead + i) % messagesQ.length;
      if (matchesViewFilter(messagesQ[slot])) {
        addFilteredSlot(slot);
      }
    }
  }

  public synchronized boolean getMessagesQViewFilterMode(IconKey iconKey) {
    return viewFilterMode.get(iconKey);
  }

  public synchronized void setMessagesQViewFilterMode(IconKey iconKey, boolean enabled) {
    viewFilterMode.put(iconKey, enabled);
  }

  private boolean matchesViewFilter(Message message) {
    return viewFilterMode.get(message.getIconKey().mapForMessageQ());
  }

  private void ensureMessageCapacity(int requiredCapacity) {
    if (requiredCapacity <= messagesQ.length) {
      return;
    }
    int newCapacity =
        Math.min(
            MAX_MESSAGES,
            Math.max(
                requiredCapacity, messagesQ.length == 0 ? INITIAL_CAPACITY : messagesQ.length * 2));
    Message[] expanded = new Message[newCapacity];
    for (int i = 0; i < messageCount; i++) {
      expanded[i] = messagesQ[(messageHead + i) % messagesQ.length];
    }
    messagesQ = expanded;
    messageHead = 0;
  }

  private void addFilteredSlot(int slot) {
    ensureFilteredCapacity(viewFilteredCount + 1);
    int index = (viewFilteredHead + viewFilteredCount) % messagesQViewFiltered.length;
    messagesQViewFiltered[index] = slot;
    viewFilteredCount++;
  }

  private void ensureFilteredCapacity(int requiredCapacity) {
    if (messagesQViewFiltered == null) {
      messagesQViewFiltered = new int[0];
    }
    if (requiredCapacity <= messagesQViewFiltered.length) {
      return;
    }
    int newCapacity =
        Math.min(
            MAX_MESSAGES,
            Math.max(
                requiredCapacity,
                messagesQViewFiltered.length == 0
                    ? INITIAL_CAPACITY
                    : messagesQViewFiltered.length * 2));
    int[] expanded = new int[newCapacity];
    for (int i = 0; i < viewFilteredCount; i++) {
      expanded[i] = messagesQViewFiltered[(viewFilteredHead + i) % messagesQViewFiltered.length];
    }
    messagesQViewFiltered = expanded;
    viewFilteredHead = 0;
  }
}
