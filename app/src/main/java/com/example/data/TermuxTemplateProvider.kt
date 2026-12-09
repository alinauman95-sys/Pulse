package com.example.data

import org.json.JSONObject

object TermuxTemplateProvider {

    fun buildConfigJson(deviceId: String, secretPin: String, displayName: String): String {
        return JSONObject().apply {
            put("device_id", deviceId)
            put("secret_pin", secretPin)
            put("display_name", displayName)
            put("broker_host", "broker.hivemq.com")
            put("broker_port", 8884)
            put("clean_session", false)
            put("allow_shell", true)
        }.toString(2)
    }

    fun buildBootScript(): String = """
        #!/data/data/com.termux/files/usr/bin/bash
        # Save as ~/.termux/boot/start-agent.sh and run: chmod +x ~/.termux/boot/start-agent.sh
        termux-wake-lock
        cd "${'$'}HOME/pulselink" || exit 1
        while true; do
          python3 agent.py >> pulselink.log 2>&1
          sleep 3
        done
    """.trimIndent()

    fun buildSetupCommands(): String = """
        pkg update -y && pkg install -y python termux-api python-pillow ffmpeg
        pip install paho-mqtt
        mkdir -p ~/.termux/boot ~/pulselink
        chmod 600 ~/pulselink/config.json 2>/dev/null || true
    """.trimIndent()
}
