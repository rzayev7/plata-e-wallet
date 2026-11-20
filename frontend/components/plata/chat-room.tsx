"use client";

import { useEffect, useRef, useState } from "react";
import { Client, type IMessage } from "@stomp/stompjs";

import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";

interface ChatMessage {
  id: string;
  sender: string;
  content: string;
  createdAt: string;
}

const WS_URL = process.env.NEXT_PUBLIC_WS_URL ?? "ws://localhost:8080/gs-guide-websocket";

export function ChatRoom({ defaultSender }: { defaultSender: string }) {
  const [sender, setSender] = useState(defaultSender);
  const [content, setContent] = useState("");
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [connected, setConnected] = useState(false);
  const clientRef = useRef<Client | null>(null);

  useEffect(() => {
    const client = new Client({
      brokerURL: WS_URL,
      reconnectDelay: 2000,
      onConnect: () => {
        setConnected(true);
        client.subscribe("/topic/messages", (message: IMessage) => {
          const body = JSON.parse(message.body) as ChatMessage;
          setMessages((prev) => [...prev, body]);
        });
      },
      onDisconnect: () => setConnected(false),
      onWebSocketClose: () => setConnected(false),
    });

    client.activate();
    clientRef.current = client;

    return () => {
      void client.deactivate();
    };
  }, []);

  function send() {
    if (!content.trim() || !clientRef.current?.connected) {
      return;
    }
    clientRef.current.publish({
      destination: "/app/chat.send",
      body: JSON.stringify({ sender, content }),
    });
    setContent("");
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2 text-sm text-muted-foreground">
        <span className={connected ? "text-green-600" : "text-red-600"}>
          {connected ? "Connected" : "Disconnected"}
        </span>
        <span>{WS_URL}</span>
      </div>

      <Card>
        <CardContent className="h-80 space-y-2 overflow-y-auto">
          {messages.length === 0 && <p className="text-sm text-muted-foreground">No messages yet.</p>}
          {messages.map((m) => (
            <div key={m.id} className="text-sm">
              <span className="font-medium">{m.sender}:</span> {m.content}
            </div>
          ))}
        </CardContent>
      </Card>

      <div className="flex gap-2">
        <Input
          value={sender}
          onChange={(e) => setSender(e.target.value)}
          placeholder="Your name"
          className="w-32"
        />
        <Input
          value={content}
          onChange={(e) => setContent(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && send()}
          placeholder="Message"
        />
        <Button onClick={send} disabled={!connected}>
          Send
        </Button>
      </div>
    </div>
  );
}
