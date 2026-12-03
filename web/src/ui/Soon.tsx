import { Icon } from "./Icon";
export const Soon = ({ icon, title, text }: { icon: string; title: string; text: string }) => (
  <main><div class="empty"><Icon name={icon} size={48} /><h1>{title}</h1><p class="note">{text}</p></div></main>
);
