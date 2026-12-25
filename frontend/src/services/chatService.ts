import { apiPost } from './api';

export interface ChatTurn {
  role: 'user' | 'assistant';
  content: string;
}

export interface ChatAnswer {
  answer: string;
  ai_generated: boolean;
  storms: { id: number; name: string }[];
}

interface ChatRequest {
  question: string;
  storm_id: number | null;
  history: ChatTurn[];
}

// The backend may try two language models of up to 12 seconds each
const TIMEOUT_MS = 30000;

export const chatService = {
  ask: (question: string, stormId: string | undefined, history: ChatTurn[]) =>
    apiPost<ChatRequest, ChatAnswer>(
      'chat',
      { question, storm_id: Number(stormId) || null, history: history.slice(-6) },
      TIMEOUT_MS
    ),
};
