import { ChatRoom } from "@/components/plata/chat-room";
import { readSession } from "@/lib/server/session";

export default async function ChatPage() {
  const session = await readSession();

  return (
    <div className="space-y-6">
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-tight">Chat</h1>
        <p className="text-sm text-muted-foreground">Test page for the websocket broadcast chat.</p>
      </div>

      <ChatRoom defaultSender={session?.firstName ?? session?.email ?? "Anonymous"} />
    </div>
  );
}
