export const API_URL = import.meta.env.VITE_HWEI_API_URL ?? "http://localhost:8080";

export interface ChatResponse {
  reply: string;
  agent: string;
  timestamp: string;
}

export async function sendMessage(message: string, fetchFn: typeof fetch = fetch): Promise<ChatResponse> {
  let response: Response;
  try {
    response = await fetchFn(`${API_URL}/api/v1/chat`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message }),
    });
  } catch {
    throw new Error("Impossible de joindre le serveur Hwei. Est-il lancé ?");
  }
  if (!response.ok) {
    throw new Error(`Le serveur Hwei a répondu ${response.status}`);
  }
  return response.json();
}

export async function isBackendUp(fetchFn: typeof fetch = fetch): Promise<boolean> {
  try {
    const response = await fetchFn(`${API_URL}/actuator/health`);
    return response.ok;
  } catch {
    return false;
  }
}
