package body Lists is
   protected body Guard is
      entry Wait when True is
      begin
         null;
      end Wait;
   end Guard;
   task body Single is separate;
   function Length (L : List) return Natural is
   begin
      return R : Natural := L.Count do
         Visit (L);
      end return;
   end Length;
begin
   Init;
end Lists;
