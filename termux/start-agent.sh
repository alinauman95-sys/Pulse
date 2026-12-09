#!/data/data/com.termux/files/usr/bin/bash
# Place at: ~/.termux/boot/start-agent.sh
# Permissions: chmod +x ~/.termux/boot/start-agent.sh
# Requires: Termux:Boot and Termux:API apps installed

termux-wake-lock
mkdir -p "$HOME/pulselink"
cd "$HOME/pulselink" || exit 1

# Infinite supervisor loop so agent auto-recovers even on fatal socket crashes
while true; do
  python3 "$HOME/pulselink/agent.py" >> "$HOME/pulselink/pulselink.log" 2>&1
  sleep 3
done
